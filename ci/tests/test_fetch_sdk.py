import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


SCRIPT = Path(__file__).resolve().parents[1] / "fetch-sdk.sh"
BASH = shutil.which("bash")


class FetchSdkTests(unittest.TestCase):
    def test_missing_token_fails_without_modifying_sdk(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            libs = root / "app" / "libs"
            libs.mkdir(parents=True)
            existing = libs / "weartak-plugin-sdk-debug.aar"
            existing.write_bytes(b"existing")
            env = dict(os.environ, CI_JOB_TOKEN="")

            result = subprocess.run(
                [BASH, str(SCRIPT)], cwd=root, env=env, capture_output=True, text=True
            )

            self.assertNotEqual(result.returncode, 0)
            self.assertIn("CI_JOB_TOKEN", result.stderr)
            self.assertEqual(existing.read_bytes(), b"existing")

    def test_corrupt_download_does_not_replace_sdk(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            libs = root / "app" / "libs"
            libs.mkdir(parents=True)
            existing = libs / "weartak-plugin-sdk-debug.aar"
            existing.write_bytes(b"existing")
            bash_env = root / "mock-curl.sh"
            bash_env.write_text(
                "curl() {\n"
                "while [ \"$#\" -gt 0 ]; do\n"
                "  if [ \"$1\" = --output ]; then printf corrupt > \"$2\"; exit 0; fi\n"
                "  shift\n"
                "done\n"
                "return 1\n"
                "}\n",
                encoding="utf-8",
            )
            env = dict(
                os.environ,
                CI_JOB_TOKEN="test-token",
                BASH_ENV=bash_env.as_posix(),
            )

            result = subprocess.run(
                [BASH, str(SCRIPT)], cwd=root, env=env, capture_output=True, text=True
            )

            self.assertNotEqual(result.returncode, 0)
            self.assertIn("checksum mismatch", result.stderr)
            self.assertEqual(existing.read_bytes(), b"existing")
            self.assertFalse((libs / "weartak-plugin-sdk-release.aar").exists())


if __name__ == "__main__":
    unittest.main()
