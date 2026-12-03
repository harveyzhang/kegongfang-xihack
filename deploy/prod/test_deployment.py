"""Offline deployment contract checks; never starts containers or reads real secrets."""
import json
import os
import shlex
import re
from pathlib import Path
import subprocess
import unittest

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent


class DeploymentContract(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.config = json.loads(subprocess.check_output([
            "docker", "compose", "--env-file", "/dev/null", "-f", str(HERE / "compose.yml"),
            "config", "--no-interpolate", "--format", "json"
        ], text=True))

    def test_complete_stack_and_resource_budget(self):
        services = self.config["services"]
        self.assertEqual(set(services), {"backend", "mysql", "redis", "minio", "nginx", "cloudflared", "publish-gate"})
        self.assertEqual(sum(int(item["mem_limit"].removesuffix("m")) for name, item in services.items() if name != "publish-gate"), 3328)
        self.assertEqual(int(services["publish-gate"]["mem_limit"].removesuffix("m")), 64)
        for name, service in services.items():
            self.assertIn("pids_limit", service, name)
            self.assertEqual(service["restart"], "no" if name == "publish-gate" else "unless-stopped")
            self.assertIn("max-size", service["logging"]["options"])

    def test_only_loopback_frontend_is_exposed(self):
        for name, service in self.config["services"].items():
            if name == "nginx":
                self.assertTrue(all(port["host_ip"] == "127.0.0.1" for port in service["ports"]))
            else:
                self.assertFalse(service.get("ports"), name)
        self.assertEqual(self.config["services"]["cloudflared"]["profiles"], ["tunnel"])
        self.assertEqual(self.config["services"]["cloudflared"]["depends_on"]["publish-gate"]["condition"], "service_completed_successfully")

    def test_dependencies_are_healthy_and_private_storage_is_persistent(self):
        services = self.config["services"]
        for name in ["mysql", "redis", "minio"]:
            self.assertEqual(services["backend"]["depends_on"][name]["condition"], "service_healthy")
            self.assertTrue(any(volume["type"] == "volume" for volume in services[name]["volumes"]))
        self.assertEqual(services["nginx"]["depends_on"]["backend"]["condition"], "service_healthy")
        self.assertTrue(self.config["networks"]["data"]["internal"])

    def test_secret_files_not_inline_credentials(self):
        for name, service in self.config["services"].items():
            for key, value in service.get("environment", {}).items():
                if any(word in key for word in ["PASSWORD", "SECRET", "TOKEN", "API_KEY"]):
                    self.assertTrue(key.endswith("_FILE"), (name, key))
        backend = self.config["services"]["backend"]
        self.assertEqual(backend["environment"]["SPRING_PROFILES_ACTIVE"], "linux")
        self.assertIn("KGF_LEDGER_PRIVATE_KEY", {Path(item["target"]).name for item in backend["secrets"]})

    def test_linux_profile_never_inherits_local_prod_defaults(self):
        profile = (ROOT / "backend/ruoyi-admin/src/main/resources/application-linux.yml").read_text()
        self.assertIn("jdbc:mysql://mysql:3306/kegongfang", profile)
        self.assertIn("host: redis", profile)
        self.assertIn("configtree:/run/secrets/", profile)
        self.assertNotIn("localhost", profile)
        self.assertIn("show-details: never", profile)
        self.assertIn("include: health", profile)

    def test_timezone_default_and_migration_align_mysql_jvm_and_jdbc(self):
        profile = (ROOT / "backend/ruoyi-admin/src/main/resources/application-linux.yml").read_text()
        self.assertIn("serverTimezone=${KGF_TIME_ZONE:UTC}", profile)
        env = {key: value for key, value in os.environ.items() if not key.startswith("KGF_")}
        env.update(KGF_MEDIA_HOST="media.example.test", KGF_PUBLIC_CLIENT_ID="fixture")
        for configured, expected in [(None, "UTC"), ("UTC", "UTC"), ("Asia/Shanghai", "Asia/Shanghai")]:
            with self.subTest(configured=configured):
                settings = dict(env)
                if configured is not None:
                    settings["KGF_TIME_ZONE"] = configured
                rendered = json.loads(subprocess.check_output([
                    "docker", "compose", "--env-file", "/dev/null", "-f", str(HERE / "compose.yml"),
                    "config", "--format", "json"
                ], text=True, env=settings))["services"]
                self.assertEqual(rendered["mysql"]["environment"]["TZ"], expected)
                self.assertIn("--default-time-zone=SYSTEM", rendered["mysql"]["command"])
                backend = rendered["backend"]["environment"]
                self.assertEqual(backend["TZ"], expected)
                self.assertEqual(backend["KGF_TIME_ZONE"], expected)
                timezone_options = [option for option in shlex.split(backend["JAVA_TOOL_OPTIONS"])
                                    if option.startswith("-Duser.timezone=")]
                self.assertEqual(timezone_options, [f"-Duser.timezone={expected}"])

    def test_nginx_service_dns_and_signed_media_boundary(self):
        config = (HERE / "nginx.conf").read_text()
        media = (HERE / "media.conf.template").read_text()
        self.assertIn("proxy_pass http://backend:8090/", config)
        self.assertNotIn("host.docker.internal", config)
        protected = re.search(r"location ~\* (\S+) \{", config).group(1)
        self.assertTrue(re.match(protected, "/prod-api/actuator/health", re.I))
        self.assertFalse(re.match(protected, "/prod-api/kgf/public/ping", re.I))
        self.assertIn("proxy_set_header Host $host", media)
        self.assertIn("proxy_pass http://minio:9000", media)
        self.assertIn("limit_except GET", media)
        self.assertIn("access_log off", media)

    def test_backend_runtime_uses_java21_tools_and_nonroot(self):
        dockerfile = (ROOT / "backend/ruoyi-admin/Dockerfile").read_text()
        self.assertIn("21-jre", dockerfile)
        self.assertIn("ffmpeg", dockerfile)
        self.assertIn("USER 10001:10001", dockerfile)
        self.assertIn("tini", dockerfile)
        self.assertNotIn("UseZGC", dockerfile)

    def test_operational_scripts_are_valid_shell(self):
        scripts = list((HERE / "bin").glob("*.sh"))
        self.assertGreaterEqual(len(scripts), 6)
        for script in scripts:
            subprocess.run(["sh", "-n", str(script)], check=True)


if __name__ == "__main__":
    unittest.main(verbosity=2)
