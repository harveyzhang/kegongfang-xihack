import importlib.util
import subprocess
import tempfile
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("boundary", Path(__file__).with_name("release_boundary.py"))
boundary = importlib.util.module_from_spec(spec)
spec.loader.exec_module(boundary)

class ReleaseBoundaryTest(unittest.TestCase):
    def test_template_env_is_allowed_but_live_env_is_not(self):
        self.assertEqual([], boundary.findings("deploy/.env.example", b"API_KEY=\n"))
        self.assertTrue(any(r[2] == "runtime-env" for r in boundary.findings("deploy/.env", b"API_KEY=\n")))

    def test_secret_and_host_reference_are_reported_without_value(self):
        secret = "sk-" + "x" * 48
        path = "/" + "Users/" + "example-owner/" + "project"
        result = boundary.findings("bad.txt", (secret + "\n" + path).encode())
        self.assertEqual({"access-token", "host-home"}, {row[2] for row in result})
        self.assertNotIn(secret, str(result))
        self.assertNotIn("example-owner", str(result))

    def test_config_requires_environment_or_empty_credentials(self):
        self.assertTrue(boundary.findings("application.yml", b"password: unsafe-example\n"))
        self.assertEqual([], boundary.findings("application.yml", ("password: " + chr(36) + "{APP_PASSWORD}\n").encode()))
        self.assertEqual([], boundary.findings("application.yml", b'password: ""\n'))

    def test_history_catches_removed_secret_when_current_tree_is_clean(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            def git(*args):
                return subprocess.run(["git", "-C", folder, *args], check=True, capture_output=True)
            git("init", "-b", "main")
            git("config", "user.name", "Boundary Test")
            git("config", "user.email", "test@example.invalid")
            (root / "config.yml").write_text("password: unsafe-example\n")
            git("add", "."); git("commit", "-m", "bad fixture")
            (root / "config.yml").write_text("password: " + chr(36) + "{APP_PASSWORD}\n")
            git("add", "."); git("commit", "-m", "clean current tree")
            self.assertEqual([], list(boundary.current(root)))
            self.assertTrue(any(row[2] == "literal-config-credential" for row in boundary.history(root)))

if __name__ == "__main__":
    unittest.main()
