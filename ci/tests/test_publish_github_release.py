import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import Mock, patch

from ci.publish_github_release import (
    NOTICE_FILES, PublishError, artifact, configuration, main, release_asset_name,
    release_inputs, release_state, verify_mirrored_source,
)


class PublisherTests(unittest.TestCase):
    def setUp(self):
        self.env = {
            "CI_DEFAULT_BRANCH": "master",
            "CI_COMMIT_BRANCH": "master",
            "CI_COMMIT_REF_PROTECTED": "true",
            "CI_PIPELINE_SOURCE": "push",
            "GITHUB_RELEASE_REPOSITORY": "example/plugin",
            "GITHUB_RELEASE_TOKEN": "test-token",
            "GITHUB_RELEASE_TAG": "Forge-Release",
            "GITHUB_RELEASE_APPLICATION_ID": "com.example.plugin",
            "GITHUB_RELEASE_ASSET_PREFIX": "EXAMPLE",
            "CI_PROJECT_PATH": "plugins/example",
            "CI_PROJECT_ID": "12",
            "CI_PIPELINE_IID": "34",
            "CI_PIPELINE_ID": "56",
            "CI_PIPELINE_URL": "https://git.example/pipelines/56",
            "CI_COMMIT_SHA": "a" * 40,
        }

    def test_configuration_requires_protected_default_branch_push(self):
        config = configuration(self.env)
        self.assertEqual(config["repository"], "example/plugin")
        for key, value in (
            ("CI_COMMIT_REF_PROTECTED", "false"),
            ("CI_PIPELINE_SOURCE", "merge_request_event"),
            ("CI_COMMIT_BRANCH", "feature"),
        ):
            with self.subTest(key=key):
                invalid = dict(self.env, **{key: value})
                with self.assertRaises(PublishError):
                    configuration(invalid)

    def test_artifact_requires_checksum_and_matching_application(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            output = root / "app/build/outputs/apk/release"
            output.mkdir(parents=True)
            apk = output / "app-release.apk"
            apk.write_bytes(b"signed apk")
            digest = hashlib.sha256(apk.read_bytes()).hexdigest()
            (output / "verified-apk.sha256").write_text(
                f"{digest}  {apk.relative_to(root).as_posix()}"
            )
            (output / "output-metadata.json").write_text(json.dumps({
                "applicationId": "com.example.plugin",
                "variantName": "release",
                "elements": [{"outputFile": apk.name, "versionName": "1.2.3", "versionCode": 12}],
            }))
            self.assertEqual(
                artifact(root, "com.example.plugin")[1:],
                (digest, "1.2.3", 12),
            )
            with self.assertRaises(PublishError):
                artifact(root, "com.other.plugin")
            (output / "verified-apk.sha256").write_text("wrong")
            with self.assertRaises(PublishError):
                artifact(root, "com.example.plugin")

    def test_release_state_rejects_unowned_or_wrong_tag(self):
        release = {
            "body": '<!-- weartak-plugin-release-v1 {"project_id":"12","pipeline_iid":34} -->',
            "tag_name": "Forge-Release",
            "prerelease": False,
        }
        self.assertEqual(release_state(release, "12", "Forge-Release")["pipeline_iid"], 34)
        with self.assertRaises(PublishError):
            release_state(release, "13", "Forge-Release")
        with self.assertRaises(PublishError):
            release_state(release, "12", "wrong-tag")

    def test_release_asset_names_preserve_plugin_case_and_pipeline(self):
        for name in ("Sextant", "LACE", "TAK-CAD", "goTenna", "MOPP"):
            for version in ("5.8.4", "5.8.4+abcdef12", "5.8.4-p42+abcdef12"):
                with self.subTest(name=name, version=version):
                    self.assertEqual(
                        release_asset_name(name, version, 42),
                        f"WearTAK-Plugin-{name}-5.8.4-p42.apk",
                    )
        self.assertEqual(
            release_asset_name("Template", "0.1.0-app-template", 34),
            "WearTAK-Plugin-Template-0.1.0-app-template-p34.apk",
        )
        with self.assertRaises(PublishError):
            release_asset_name("Sextant", "5.8.4-p41+abcdef12", 42)

    def test_main_publishes_verified_filename_and_retains_existing_assets(self):
        self.run_publication()

    def test_main_reuses_verified_asset_on_retry(self):
        self.run_publication(existing=True)

    def test_main_does_not_publish_release_when_upload_checksum_differs(self):
        self.run_publication(corrupt=True)

    def test_main_does_not_upload_when_notice_is_missing(self):
        self.run_publication(missing_notice=True)

    def test_main_does_not_upload_when_notice_is_modified(self):
        self.run_publication(corrupt_notice=True)

    def test_source_must_be_contained_in_mirrored_main(self):
        source = "a" * 40
        head = "b" * 40
        api = Mock()
        api.request.side_effect = lambda method, path, **kwargs: (
            {"object": {"sha": head}} if path == "git/ref/heads/main" else
            {"status": "ahead", "merge_base_commit": {"sha": source}}
        )
        verify_mirrored_source(api, source)
        api.request.side_effect = lambda method, path, **kwargs: (
            {"object": {"sha": head}} if path == "git/ref/heads/main" else
            {"status": "diverged", "merge_base_commit": {"sha": "c" * 40}}
        )
        with patch("ci.publish_github_release.time.sleep"), self.assertRaises(PublishError):
            verify_mirrored_source(api, source)

    def test_release_inputs_reject_changed_sdk_and_unlisted_dependency(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            (root / "ci").mkdir()
            (root / "ci/fetch-sdk.sh").write_bytes(b"approved sdk")
            (root / "LICENSE").write_bytes(b"license")
            (root / "ci/notices.txt").write_bytes(b"org.example:library:1.1 - Apache-2.0\n")
            (root / "ci-release-dependencies.txt").write_text(
                r"\--- org.example:library:1.0 -> 1.1" + "\n"
            )
            sha = lambda data: hashlib.sha256(data).hexdigest()
            notices = {
                "GPL-3.0.txt": (Path("LICENSE"), sha(b"license"), "unused", 7),
                "THIRD-PARTY-NOTICES.txt": (
                    Path("ci/notices.txt"), sha(b"org.example:library:1.1 - Apache-2.0\n"),
                    "unused", 1,
                ),
            }
            with (
                patch("ci.publish_github_release.SDK_FETCH_SHA256", sha(b"approved sdk")),
                patch.dict("ci.publish_github_release.NOTICE_FILES", notices, clear=True),
            ):
                release_inputs(root)
                (root / "ci-release-dependencies.txt").write_text(
                    r"\--- org.example:library:1.2" + "\n"
                )
                with self.assertRaisesRegex(PublishError, "Missing runtime dependency"):
                    release_inputs(root)
                (root / "ci/fetch-sdk.sh").write_bytes(b"changed sdk")
                with self.assertRaisesRegex(PublishError, "SDK fetch inputs changed"):
                    release_inputs(root)

    def run_publication(self, *, existing=False, corrupt=False, missing_notice=False, corrupt_notice=False):
        with tempfile.TemporaryDirectory() as temporary:
            apk = Path(temporary) / "app-release.apk"
            contents = b"unchanged signed apk"
            apk.write_bytes(contents)
            digest = hashlib.sha256(contents).hexdigest()
            filename = "WearTAK-Plugin-EXAMPLE-5.8.4-p34.apk"
            old_asset = {"id": 7, "name": "EXAMPLE-5.8.4-p34.apk"}
            new_asset = {
                "id": 8, "name": filename, "label": filename,
                "state": "uploaded", "size": len(contents),
            }
            notice_assets = [
                {"id": 20 + i, "name": name, "state": "uploaded"}
                for i, name in enumerate(NOTICE_FILES)
            ]
            if missing_notice:
                notice_assets.pop()
            assets = [old_asset, *notice_assets, new_asset] if existing else [old_asset, *notice_assets]
            release = {
                "id": 9, "tag_name": self.env["GITHUB_RELEASE_TAG"],
                "draft": False, "prerelease": False,
                "body": '<!-- weartak-plugin-release-v1 '
                        '{"project_id":"12","pipeline_iid":33} -->',
            }
            api = Mock()
            api.assets.side_effect = lambda release_id: list(assets)
            notice_digests = {
                20 + i: (spec[3], spec[2]) for i, spec in enumerate(NOTICE_FILES.values())
            }
            api.download_digest.side_effect = lambda asset_id: (
                (notice_digests[asset_id][0], "0" * 64) if corrupt_notice and asset_id == 20 else
                notice_digests[asset_id] if asset_id in notice_digests else
                (len(contents), "0" * 64 if corrupt else digest)
            )

            def request(method, path, data=None, **kwargs):
                if method == "GET" and path == "":
                    return {
                        "full_name": self.env["GITHUB_RELEASE_REPOSITORY"],
                        "archived": False, "disabled": False, "default_branch": "main",
                    }
                if method == "GET" and path == "git/ref/heads/main":
                    return {"object": {"sha": self.env["CI_COMMIT_SHA"]}}
                if method == "GET" and path.startswith("git/ref/tags/"):
                    return {"ref": f"refs/tags/{self.env['GITHUB_RELEASE_TAG']}"}
                if method == "GET" and path.startswith("releases/"):
                    return dict(release)
                if method == "POST" and path.startswith("releases/9/assets?"):
                    self.assertIn(f"name={filename}", path)
                    self.assertEqual(data, contents)
                    self.assertTrue(kwargs["binary"])
                    assets.append(new_asset)
                    return new_asset
                if method == "PATCH" and path == "releases/9":
                    release.update(data)
                    return dict(release)
                if method == "POST" and path == "dispatches":
                    return None
                self.fail(f"Unexpected API request: {method} {path}")

            api.request.side_effect = request
            with (
                patch.dict("os.environ", self.env, clear=True),
                patch("ci.publish_github_release.artifact", return_value=(
                    apk, digest, "5.8.4-p34+abcdef12", 5840034,
                )),
                patch("ci.publish_github_release.release_inputs"),
                patch("ci.publish_github_release.GitHub", return_value=api),
            ):
                self.assertEqual(main(), 1 if corrupt or missing_notice or corrupt_notice else 0)
            self.assertEqual(apk.read_bytes(), contents)
            self.assertIn(old_asset, assets)
            self.assertEqual(release["tag_name"], self.env["GITHUB_RELEASE_TAG"])
            uploads = [
                call for call in api.request.call_args_list
                if call.args[0] == "POST" and "/assets?" in call.args[1]
            ]
            self.assertEqual(len(uploads), 0 if existing or missing_notice or corrupt_notice else 1)
            release_updates = [
                call for call in api.request.call_args_list if call.args[0] == "PATCH"
            ]
            self.assertEqual(len(release_updates), 0 if corrupt or missing_notice or corrupt_notice else 1)
            if not corrupt and not missing_notice and not corrupt_notice:
                self.assertIn("**5.8.4-p34+abcdef12**", release["body"])
                self.assertIn("**5840034**", release["body"])
                self.assertIn(digest, release["body"])
                self.assertIn("Not for operational use", release["body"])
                self.assertIn("THIRD-PARTY-NOTICES.txt", release["body"])
                self.assertIn(self.env["CI_COMMIT_SHA"], release["body"])


if __name__ == "__main__":
    unittest.main()
