"""Offline handler regressions; --real-compose-fixture explicitly opts into isolated daemon tests."""
import contextlib
import io
import os
import runpy
from pathlib import Path
import subprocess
import tempfile
import sys
import unittest
from unittest import mock

HERE = Path(__file__).resolve().parent


class DockerCommandFixture(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="kgf-linux-ops-")
        self.addCleanup(self.temp.cleanup)
        self.base = Path(self.temp.name)
        self.bin = self.base / "bin"
        self.bin.mkdir()
        self.log = self.base / "calls"
        self.settings = self.base / "linux.env"
        self.settings.write_text("KGF_PUBLIC_CLIENT_ID=fixture\n")
        self.env = {**os.environ, "PATH": str(self.bin) + os.pathsep + os.environ["PATH"],
                    "KGF_PROD_ENV_FILE": str(self.settings), "KGF_PROJECT_NAME": "kegongfang-linux-test",
                    "MOCK_LOG": str(self.log), "KGF_MEDIA_HOST": "media.example.test", "KGF_PUBLIC_CLIENT_ID": "fixture"}
        self.command("docker", f"#!{sys.executable}\n" + r'''import json, os, subprocess, sys, time
from pathlib import Path
args = sys.argv[1:]
with open(os.environ["MOCK_LOG"], "a") as log:
    log.write(" ".join(args) + "\n")
services = ["mysql", "redis", "minio", "backend", "nginx", "cloudflared"]
ids = {service: str(index + 1) * 64 for index, service in enumerate(services)}
if args[-4:] == ["ps", "--status", "running", "--services"]:
    print(os.environ.get("MOCK_RUNNING", "mysql redis minio backend nginx").replace(" ", "\n"))
elif "start" in args:
    if "--wait" in args:
        print("unknown flag: --wait", file=sys.stderr)
        raise SystemExit(1)
    if args[-1] == os.environ.get("MOCK_START_FAIL_SERVICE"):
        raise SystemExit(23)
elif len(args) >= 4 and args[-4:-1] == ["ps", "--all", "--quiet"]:
    service = args[-1]
    if service != os.environ.get("MOCK_MISSING_SERVICE"):
        print(ids[service])
        if service == os.environ.get("MOCK_MULTIPLE_SERVICE"):
            print("a" * 64)
elif args[:1] == ["inspect"]:
    service = next(name for name, value in ids.items() if value == args[-1])
    if service == os.environ.get("MOCK_INSPECT_FAIL_SERVICE"):
        raise SystemExit(1)
    if service == os.environ.get("MOCK_INSPECT_CHILD_HANG_SERVICE"):
        child = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(10)"])
        Path(os.environ["MOCK_LOG"] + ".child-pid").write_text(str(child.pid))
        child.wait()
    if service == os.environ.get("MOCK_INSPECT_HANG_SERVICE"):
        time.sleep(10)
    states = json.loads(os.environ.get("MOCK_" + service.upper() + "_STATES", '["running healthy"]'))
    counter = Path(os.environ["MOCK_LOG"] + "." + service)
    count = int(counter.read_text()) if counter.exists() else 0
    counter.write_text(str(count + 1))
    print(states[min(count, len(states) - 1)])
elif any("mysqldump" in arg for arg in args):
    if os.environ.get("MOCK_DUMP_FAIL", "1") == "1":
        print("simulated dump failure", file=sys.stderr)
        raise SystemExit(1)
    print("fixture SQL")
elif args[:2] == ["run", "--rm"]:
    for name in ["minio-data.tar.gz", "redis-data.tar.gz"]:
        (Path(os.environ["MOCK_BACKUP_DIR"]) / name).touch()
''')

    def command(self, name, body):
        path = self.bin / name
        path.write_text(body)
        path.chmod(0o755)

    def run_script(self, name, *args):
        return subprocess.run(["sh", str(HERE / "bin" / name), *args], env=self.env, text=True, capture_output=True, timeout=8)

    def calls(self):
        return self.log.read_text() if self.log.exists() else ""


class OperationsBoundary(DockerCommandFixture):
    def test_compose_refuses_development_project_before_any_docker_call(self):
        self.env["KGF_PROJECT_NAME"] = "kegongfang-dev"
        result = self.run_script("compose.sh", "stop")
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.calls(), "")

    def test_destructive_or_external_steps_require_exact_intent(self):
        for name in ["bootstrap-db.sh", "bootstrap-storage.sh", "backup.sh", "restore.sh", "publish.sh"]:
            result = self.run_script(name)
            self.assertNotEqual(result.returncode, 0, name)
        self.assertEqual(self.calls(), "")

    def test_failed_dump_preserves_partial_backup_and_resumes_only_previously_running_services(self):
        destination = self.base / "backup"
        result = self.run_script("backup.sh", "--confirm-stop-writes", str(destination))
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse((destination / "COMPLETE").exists())
        calls = self.calls()
        for service in ["mysql", "redis", "minio", "backend", "nginx"]:
            self.assertIn(f"start {service}", calls)
        self.assertNotIn("start cloudflared", calls)
        self.assertNotIn("down", calls)
        self.assertNotIn("volume rm", calls)
        self.assertNotIn("kegongfang-dev", calls)

    def test_unhealthy_storage_during_recovery_never_opens_business_or_ingress(self):
        self.env["MOCK_MINIO_STATES"] = '["running unhealthy"]'
        result = self.run_script("backup.sh", "--confirm-stop-writes", str(self.base / "backup"))
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("start minio", self.calls())
        for service in ["backend", "nginx", "cloudflared"]:
            self.assertNotIn(f"start {service}", self.calls())
        self.assertIn("manual recovery", result.stderr)

    def test_complete_snapshot_still_returns_error_if_runtime_recovery_fails(self):
        destination = self.base / "backup"
        self.env.update(MOCK_DUMP_FAIL="0", MOCK_MINIO_STATES='["running unhealthy"]', MOCK_BACKUP_DIR=str(destination))
        result = self.run_script("backup.sh", "--confirm-stop-writes", str(destination))
        self.assertTrue((destination / "COMPLETE").exists(), result.stderr)
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("start backend", self.calls())

    def test_compose_240_recovers_original_containers_without_up_or_create(self):
        destination = self.base / "backup"
        self.env.update(MOCK_DUMP_FAIL="0", MOCK_BACKUP_DIR=str(destination))
        result = self.run_script("backup.sh", "--confirm-stop-writes", str(destination))
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertTrue((destination / "COMPLETE").exists())
        calls = self.calls().splitlines()
        starts = [line.rsplit(" ", 1)[1] for line in calls if " start " in line]
        self.assertEqual(starts, ["mysql", "redis", "minio", "backend", "nginx"])
        self.assertFalse(any(" up " in line or " create " in line or "--wait" in line for line in calls))

    def test_failed_start_never_opens_later_stages(self):
        self.env["MOCK_START_FAIL_SERVICE"] = "minio"
        result = self.run_script("backup.sh", "--confirm-stop-writes", str(self.base / "backup"))
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("manual recovery", result.stderr)
        for service in ["backend", "nginx", "cloudflared"]:
            self.assertNotIn(f" start {service}", self.calls())

    def test_failed_backend_health_never_opens_ingress(self):
        self.env["MOCK_BACKEND_STATES"] = '["running unhealthy"]'
        result = self.run_script("backup.sh", "--confirm-stop-writes", str(self.base / "backup"))
        self.assertNotEqual(result.returncode, 0)
        self.assertIn(" start backend", self.calls())
        for service in ["nginx", "cloudflared"]:
            self.assertNotIn(f" start {service}", self.calls())

    def test_previously_running_tunnel_without_healthcheck_resumes_last(self):
        self.env.update(MOCK_RUNNING="mysql redis minio backend nginx cloudflared",
                        MOCK_CLOUDFLARED_STATES='["running none"]')
        result = self.run_script("backup.sh", "--confirm-stop-writes", str(self.base / "backup"))
        self.assertNotEqual(result.returncode, 0)  # The dump failed, even though recovery succeeded.
        self.assertNotIn("manual recovery", result.stderr)
        self.assertIn(" start cloudflared", self.calls())


    def test_restore_refuses_primary_project_without_reading_backup_or_docker(self):
        self.env["KGF_PROJECT_NAME"] = "kegongfang-linux"
        result = self.run_script("restore.sh", "--confirm-new-target", "/unused")
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.calls(), "")

    def test_existing_restore_volume_is_never_overwritten(self):
        self.env["KGF_PROJECT_NAME"] = "kegongfang-linux-restore-fixture"
        backup = self.base / "restore-source"
        backup.mkdir()
        (backup / "COMPLETE").touch()
        (backup / "SHA256SUMS").touch()
        self.command("sha256sum", "#!/bin/sh\nexit 0\n")
        result = self.run_script("restore.sh", "--confirm-new-target", str(backup))
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("already exists", result.stderr)
        self.assertNotIn("create mysql", self.calls())
        self.assertNotIn("volume rm", self.calls())

    def gate_fixture(self):
        self.command("cat", "#!/bin/sh\nprintf 'fixture-not-a-secret'\n")
        self.command("mysql", '''#!/bin/sh
case "$*" in
  *"FROM sys_user WHERE status='0'"*) echo "${MOCK_SEEDED_ACTIVE:-0}" ;;
  *'FROM sys_user'*) echo "${MOCK_ADMIN:-1}" ;;
  *'FROM sys_client'*) echo 1 ;;
  *"config_key='kgf-course' AND status="*) echo 1 ;;
  *"WHERE status='0'"*) echo 1 ;;
  *) echo "${MOCK_STORAGE:-2}" ;;
esac
''')

    def test_public_gate_rejects_seed_administrator_password(self):
        self.gate_fixture()
        self.env["MOCK_ADMIN"] = "0"
        result = self.run_script("public-gate.sh")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("initial administrator", result.stderr)

    def test_public_gate_requires_explicit_private_storage_and_registered_client(self):
        self.gate_fixture()
        self.env["MOCK_STORAGE"] = "0"
        result = self.run_script("public-gate.sh")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("private OSS", result.stderr)
        self.env["MOCK_STORAGE"] = "2"
        self.assertEqual(self.run_script("public-gate.sh").returncode, 0)

    def test_public_gate_rejects_non_admin_example_accounts_too(self):
        self.gate_fixture()
        self.env["MOCK_ADMIN"] = "1"
        self.env["MOCK_SEEDED_ACTIVE"] = "1"
        result = self.run_script("public-gate.sh")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("initial/example account", result.stderr)


class ServiceHealthWait(DockerCommandFixture):
    def test_starting_health_is_polled_until_healthy(self):
        self.env["MOCK_MINIO_STATES"] = '["running starting", "running healthy"]'
        result = self.run_script("wait-service.sh", "minio", "4")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(sum(line.startswith("inspect ") for line in self.calls().splitlines()), 2)

    def test_core_services_without_healthcheck_fail_closed(self):
        for service in ["mysql", "redis", "minio", "backend", "nginx"]:
            with self.subTest(service=service):
                self.env["MOCK_" + service.upper() + "_STATES"] = '["running none"]'
                result = self.run_script("wait-service.sh", service, "2")
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("healthcheck", result.stderr)

    def test_tunnel_without_healthcheck_accepts_running(self):
        self.env["MOCK_CLOUDFLARED_STATES"] = '["running none"]'
        self.assertEqual(self.run_script("wait-service.sh", "cloudflared", "2").returncode, 0)

    def test_bad_container_states_fail_without_waiting_for_timeout(self):
        for state in ["running unhealthy", "exited healthy", "restarting healthy", "dead none", "paused healthy"]:
            with self.subTest(state=state):
                self.env["MOCK_MINIO_STATES"] = '["' + state + '"]'
                result = self.run_script("wait-service.sh", "minio", "2")
                self.assertNotEqual(result.returncode, 0)
                self.assertNotIn("Timed out", result.stderr)

    def test_tunnel_with_healthcheck_must_be_healthy(self):
        self.env["MOCK_CLOUDFLARED_STATES"] = '["running unhealthy"]'
        self.assertNotEqual(self.run_script("wait-service.sh", "cloudflared", "2").returncode, 0)

    def test_missing_or_multiple_containers_fail_closed(self):
        for key in ["MOCK_MISSING_SERVICE", "MOCK_MULTIPLE_SERVICE"]:
            with self.subTest(key=key):
                self.env[key] = "minio"
                result = self.run_script("wait-service.sh", "minio", "2")
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("one existing container", result.stderr)
                self.env.pop(key)
        self.assertNotIn("inspect ", self.calls())

    def test_inspection_error_fails_closed(self):
        self.env["MOCK_INSPECT_FAIL_SERVICE"] = "minio"
        result = self.run_script("wait-service.sh", "minio", "2")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("inspect", result.stderr)

    def test_health_timeout_is_bounded(self):
        self.env["MOCK_MINIO_STATES"] = '["running starting"]'
        result = self.run_script("wait-service.sh", "minio", "1")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Timed out", result.stderr)

    def test_unresponsive_daemon_is_also_bounded(self):
        self.env["MOCK_INSPECT_HANG_SERVICE"] = "minio"
        result = self.run_script("wait-service.sh", "minio", "3")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("inspect", result.stderr)

    def test_timeout_terminates_docker_cli_children_too(self):
        import signal
        self.env["MOCK_INSPECT_CHILD_HANG_SERVICE"] = "minio"
        result = self.run_script("wait-service.sh", "minio", "2")
        self.assertNotEqual(result.returncode, 0)
        child = int(Path(str(self.log) + ".child-pid").read_text())

        def cleanup_child():
            try:
                os.kill(child, signal.SIGKILL)
            except ProcessLookupError:
                pass

        self.addCleanup(cleanup_child)
        state = subprocess.run(["ps", "-p", str(child), "-o", "stat="], text=True, capture_output=True).stdout.strip()
        self.assertTrue(not state or state.startswith("Z"), "Docker CLI child survived the wait deadline")

    def test_invalid_service_or_timeout_never_contacts_docker(self):
        for service, seconds in [("other", "2"), ("mysql", "0"), ("mysql", "-1"), ("mysql", "x")]:
            with self.subTest(service=service, seconds=seconds):
                self.assertNotEqual(self.run_script("wait-service.sh", service, seconds).returncode, 0)
        self.assertEqual(self.calls(), "")


class PreflightTimeZone(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="kgf-timezone-preflight-")
        self.addCleanup(self.temp.cleanup)
        base = Path(self.temp.name)
        secrets = base / "secrets"
        secrets.mkdir()
        for name in ["MYSQL_ROOT_PASSWORD", "KGF_DB_PASSWORD", "KGF_REDIS_PASSWORD", "MINIO_ROOT_USER",
                     "MINIO_ROOT_PASSWORD", "KGF_JWT_SECRET", "KGF_LEDGER_PRIVATE_KEY", "KGF_LEDGER_PUBLIC_KEY",
                     "KGF_TRACK_SALT", "KGF_HEALTH_PASSWORD", "KGF_S3_ACCESS_KEY", "KGF_S3_SECRET_KEY"]:
            (secrets / name).write_text("synthetic-fixture-value-never-a-real-secret")
            (secrets / name).chmod(0o600)
        self.settings = base / "linux.env"
        self.parameters = ("KGF_MEDIA_HOST=media.example.test\nKGF_PUBLIC_CLIENT_ID=fixture\n"
                           "KGF_BACKEND_IMAGE=fixture:release-1\nKGF_FRONTEND_IMAGE=fixture:release-1\n"
                           f"KGF_SECRETS_DIR={secrets}\nKGF_PROVIDER_CONFIG_DIR={base}\n")

    def run_preflight(self, parameters="", shell_timezone=None):
        self.settings.write_text(self.parameters + parameters)
        env = {"KGF_PROD_ENV_FILE": str(self.settings)}
        if shell_timezone is not None:
            env["KGF_TIME_ZONE"] = shell_timezone
        read_text = Path.read_text

        def fixture_meminfo(path, *args, **kwargs):
            if str(path) == "/proc/meminfo":
                return "MemTotal: 4194304 kB\n"
            return read_text(path, *args, **kwargs)

        output = io.StringIO()
        with mock.patch.dict(os.environ, env, clear=True), mock.patch.object(Path, "read_text", fixture_meminfo), \
                contextlib.redirect_stdout(output):
            try:
                runpy.run_path(str(HERE / "preflight.py"), run_name="__main__")
            except SystemExit as error:
                return str(error), output.getvalue()
        return None, output.getvalue()

    def test_supported_timezones_and_legacy_default_pass(self):
        for parameters, shell, expected in [("", None, "UTC"), ("KGF_TIME_ZONE=UTC\n", "UTC", "UTC"),
                                             ("KGF_TIME_ZONE=Asia/Shanghai\n", None, "Asia/Shanghai")]:
            with self.subTest(parameters=parameters, shell=shell):
                error, output = self.run_preflight(parameters, shell)
                self.assertIsNone(error)
                self.assertIn(f"time zone {expected}", output)

    def test_unsupported_or_empty_timezone_fails_before_host_checks(self):
        for zone in ["Europe/London", "GMT+8", "+08:00", "Asia/Shanghai&serverTimezone=UTC", ""]:
            with self.subTest(zone=zone):
                error, _ = self.run_preflight(f"KGF_TIME_ZONE={zone}\n")
                self.assertIsNotNone(error)
                self.assertIn("KGF_TIME_ZONE", error)

    def test_conflicting_shell_override_is_rejected(self):
        for parameters, shell in [("KGF_TIME_ZONE=Asia/Shanghai\n", "UTC"),
                                  ("KGF_TIME_ZONE=UTC\n", "Asia/Shanghai"), ("", "Asia/Shanghai")]:
            with self.subTest(parameters=parameters, shell=shell):
                error, _ = self.run_preflight(parameters, shell)
                self.assertIsNotNone(error)
                self.assertIn("override", error)

    def test_duplicate_timezone_is_rejected(self):
        error, _ = self.run_preflight("KGF_TIME_ZONE=UTC\nKGF_TIME_ZONE=Asia/Shanghai\n")
        self.assertIsNotNone(error)
        self.assertIn("Duplicate", error)


def run_real_compose_fixture():
    """Opt-in daemon regression: six 32 MiB containers, no ports, networks, or business volumes."""
    import json
    import shutil
    import time
    import uuid

    image = os.environ.get("KGF_FIXTURE_IMAGE")
    if not image:
        raise SystemExit("Set KGF_FIXTURE_IMAGE to an already verified local Alpine-compatible image; no image is pulled")
    project = "kegongfang-linux-wait-fixture-" + uuid.uuid4().hex[:12]
    services = ["mysql", "redis", "minio", "backend", "nginx", "cloudflared"]

    def command(*args, check=True, env=None):
        result = subprocess.run(args, env=env, text=True, capture_output=True, timeout=40)
        if check and result.returncode:
            raise AssertionError(f"Command failed: {args}: {result.stderr}")
        return result

    command("docker", "image", "inspect", image)
    print("REAL_COMPOSE_VERSION=" + command("docker", "compose", "version", "--short").stdout.strip(), flush=True)
    with tempfile.TemporaryDirectory(prefix="kgf-real-compose-") as temporary:
        base = Path(temporary)
        binary = base / "bin"
        binary.mkdir()
        for name in ["backup.sh", "compose.sh", "wait-service.sh"]:
            shutil.copy2(HERE / "bin" / name, binary / name)
        settings = base / "linux.env"
        settings.write_text("KGF_PUBLIC_CLIENT_ID=synthetic-fixture\n")
        env = {**os.environ, "KGF_PROJECT_NAME": project, "KGF_PROD_ENV_FILE": str(settings),
               "KGF_BACKUP_IMAGE": image}
        config = {"services": {}}
        for service in services:
            spec = {"image": image, "pull_policy": "never", "network_mode": "none",
                    "mem_limit": "32m", "cpus": 0.2, "pids_limit": 16,
                    "command": ["sh", "-c", "exec sleep 600"],
                    "environment": {"FIXTURE_MARKER": "original"}}
            if service != "cloudflared":
                spec["healthcheck"] = {"test": ["CMD-SHELL", "test ! -f /tmp/fail"],
                                       "interval": "1s", "timeout": "1s", "retries": 1, "start_period": "1s"}
            else:
                spec["profiles"] = ["tunnel"]
            config["services"][service] = spec
        compose_file = base / "compose.yml"
        compose_file.write_text(json.dumps(config))

        def compose(*args, check=True):
            return command("sh", str(binary / "compose.sh"), "--profile", "tunnel", *args, check=check, env=env)

        def ids():
            return {service: compose("ps", "--all", "--quiet", service).stdout.strip() for service in services}

        def inspect(container):
            return json.loads(command("docker", "inspect", container).stdout)[0]

        def wait_healthy(service):
            return command("sh", str(binary / "wait-service.sh"), service, "12", env=env)

        try:
            compose("up", "--detach")
            for service in services:
                wait_healthy(service)
            original = ids()
            assert all(original.values()), original
            probe = compose("start", "--wait", "--help", check=False)
            print("START_WAIT_CLI_EXIT=" + str(probe.returncode), flush=True)

            # Configuration drift must not be adopted by recovering already-created containers.
            config["services"]["backend"]["environment"]["FIXTURE_MARKER"] = "drifted"
            compose_file.write_text(json.dumps(config))
            result = command("sh", str(binary / "backup.sh"), "--confirm-stop-writes", str(base / "failed-dump"),
                             check=False, env=env)
            assert result.returncode != 0 and not (base / "failed-dump/COMPLETE").exists(), result.stdout
            assert "manual recovery" not in result.stderr, result.stderr
            assert ids() == original, "Recovery replaced existing containers"
            for service, container in original.items():
                state = inspect(container)
                assert state["State"]["Status"] == "running", (service, state["State"])
                assert "FIXTURE_MARKER=original" in state["Config"]["Env"], service
                wait_healthy(service)
            print("PASS recovery_keeps_container_ids_and_original_configuration", flush=True)

            command("docker", "exec", original["minio"], "touch", "/tmp/fail")
            deadline = time.monotonic() + 8
            while inspect(original["minio"])["State"]["Health"]["Status"] != "unhealthy":
                assert time.monotonic() < deadline, "Fixture did not become unhealthy"
                time.sleep(0.2)
            result = command("sh", str(binary / "backup.sh"), "--confirm-stop-writes", str(base / "unhealthy-data"),
                             check=False, env=env)
            assert result.returncode != 0 and "stopped at minio" in result.stderr, result.stderr
            assert ids() == original
            for service in ["backend", "nginx", "cloudflared"]:
                assert inspect(original[service])["State"]["Status"] == "exited", service
            print("PASS unhealthy_data_keeps_business_and_ingress_stopped", flush=True)
        finally:
            compose("down", "--timeout", "2", "--remove-orphans")
            leftovers = command("docker", "ps", "--all", "--quiet", "--filter",
                                "label=com.docker.compose.project=" + project).stdout.strip()
            assert not leftovers, "Fixture containers remain: " + leftovers
            print("CLEANUP_PASS project=" + project, flush=True)


if __name__ == "__main__":
    if sys.argv[1:] == ["--real-compose-fixture"]:
        run_real_compose_fixture()
    else:
        unittest.main(verbosity=2)
