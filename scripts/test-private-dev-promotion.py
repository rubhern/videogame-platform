#!/usr/bin/env python3
"""Offline regressions for the promotion trust/SSH/runtime boundary."""

import contextlib
import copy
import importlib.machinery
import importlib.util
import io
import json
import os
import re
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import Mock, patch
import urllib.error
import zipfile

import private_dev_promotion as policy
import public_production_integration as release

ROOT = Path(__file__).resolve().parents[1]
loader = importlib.machinery.SourceFileLoader("promotion_host", str(ROOT / "deploy/private-dev/bin/promote-private-dev"))
spec = importlib.util.spec_from_loader(loader.name, loader)
host = importlib.util.module_from_spec(spec)
loader.exec_module(host)
REVISION = "a" * 40
DIGEST = "sha256:" + "b" * 64
COMMAND = f"promote {REVISION} {DIGEST} 123 2"


def run_record(workflow="build-and-verify.yml", run_id=123):
    return {
        "id": run_id, "head_repository": {"full_name": policy.REPOSITORY},
        "event": "push", "head_branch": "main", "head_sha": REVISION,
        "path": f".github/workflows/{workflow}", "status": "completed",
        "conclusion": "success", "run_attempt": 2, "run_started_at": "2026-10-05T10:00:00Z",
    }


def api_fixture():
    values = {
        "/actions/runs/123": run_record(),
        f"/actions/workflows/build-and-verify.yml/runs?head_sha={REVISION}&branch=main&event=push&per_page=100": {
            "total_count": 1, "workflow_runs": [run_record()],
        },
        "/actions/runs/123/jobs?filter=latest&per_page=100": {
            "total_count": 2, "jobs": [
                {"name": name, "conclusion": "success"}
                for name in ("Required quality gate", "Publish immutable application image")
            ],
        },
        f"/compare/{REVISION}...main": {"status": "ahead", "merge_base_commit": {"sha": REVISION}},
        f"/actions/workflows/security.yml/runs?head_sha={REVISION}&branch=main&event=push&per_page=100": {
            "total_count": 1, "workflow_runs": [run_record("security.yml", 456)],
        },
        "/actions/runs/456": run_record("security.yml", 456),
        "/actions/runs/456/jobs?filter=latest&per_page=100": {
            "total_count": 1, "jobs": [{"name": "Required security gate", "conclusion": "success"}],
        },
        "/actions/runs/123/artifacts?per_page=100": {
            "total_count": 1, "artifacts": [{
                "id": 789, "name": f"application-image-publication-{REVISION}", "expired": False,
                "created_at": "2026-10-05T10:30:00Z",
            }],
        },
        "/environments/dev": {
            "protection_rules": [{"type": "branch_policy"}], "can_admins_bypass": False,
            "deployment_branch_policy": {"protected_branches": False, "custom_branch_policies": True},
        },
        "/environments/dev/deployment-branch-policies?per_page=100": {
            "total_count": 1, "branch_policies": [{"name": "main", "type": "branch"}],
        },
    }
    bundle = io.BytesIO()
    with zipfile.ZipFile(bundle, "w") as archive:
        archive.writestr("published-image.txt",
                        f"tag={policy.IMAGE_REPOSITORY}:{REVISION}\ndigest={policy.IMAGE_REPOSITORY}@{DIGEST}\n")
    values["/actions/artifacts/789/zip"] = bundle.getvalue()
    return values, Mock(request=lambda path, **_kwargs: copy.deepcopy(values[path]))


class EvidenceTests(unittest.TestCase):
    def test_transient_reads_recover_with_bounded_backoff(self):
        for failure in (502, 503, 504, 500, "network", "timeout"):
            with self.subTest(failure=failure):
                error = (urllib.error.URLError("private detail") if failure == "network" else
                         TimeoutError("private detail") if failure == "timeout" else
                         urllib.error.HTTPError(policy.API_ROOT, failure, "private detail", {}, None))
                opener = Mock()
                opener.open.side_effect = [error, io.BytesIO(b'{"id":123}')]
                with patch.object(policy.urllib.request, "build_opener", return_value=opener), \
                        patch.object(policy.time, "sleep") as sleep:
                    self.assertEqual(policy.GitHub().request("/actions/runs/123"), {"id": 123})
                self.assertEqual(opener.open.call_count, 2)
                sleep.assert_called_once_with(1)

    def test_persistent_failure_is_bounded_and_sanitized(self):
        opener = Mock()
        opener.open.side_effect = [urllib.error.HTTPError(
            policy.API_ROOT, 502, "private detail", {}, None) for _ in range(policy.READ_ATTEMPTS)]
        with patch.object(policy.urllib.request, "build_opener", return_value=opener), \
                patch.object(policy.time, "sleep") as sleep:
            with self.assertRaisesRegex(policy.Refused, r"HTTP 502") as caught:
                policy.GitHub().request("/actions/runs/123")
        self.assertNotIn("private detail", str(caught.exception))
        self.assertEqual(opener.open.call_count, 5)
        self.assertEqual([call.args[0] for call in sleep.call_args_list], [1, 2, 4, 8])

    def test_permanent_http_failures_are_not_retried(self):
        for status in (401, 403, 404, 429):
            with self.subTest(status=status):
                opener = Mock()
                opener.open.side_effect = urllib.error.HTTPError(policy.API_ROOT, status, "", {}, None)
                with patch.object(policy.urllib.request, "build_opener", return_value=opener), \
                        patch.object(policy.time, "sleep") as sleep:
                    with self.assertRaisesRegex(policy.Refused, f"HTTP {status}"):
                        policy.GitHub().request("/actions/runs/123")
                self.assertEqual(opener.open.call_count, 1)
                sleep.assert_not_called()

    def test_storage_retry_reacquires_redirect_without_forwarding_token(self):
        opener = Mock()
        opener.open.side_effect = [urllib.error.HTTPError(
            policy.API_ROOT, 302, "", {"Location": "https://storage.example/signed"}, None)
            for _ in range(2)]
        with patch.object(policy.urllib.request, "build_opener", return_value=opener), \
                patch.object(policy.time, "sleep"), \
                patch.object(policy.urllib.request, "urlopen", side_effect=[
                    urllib.error.HTTPError("https://storage.example/signed", 502, "", {}, None),
                    io.BytesIO(b"publication"),
                ]) as storage:
            self.assertEqual(policy.GitHub("test-only-token").request(
                "/actions/artifacts/1/zip", archive=True), b"publication")
        self.assertEqual(opener.open.call_count, 2)
        self.assertTrue(all(call.args == ("https://storage.example/signed",)
                            for call in storage.call_args_list))

    def test_receipt_summary_preserves_failure_and_refuses_forged_metadata(self):
        receipt = {
            "sourceRevision": REVISION, "image": f"{policy.IMAGE_REPOSITORY}@{DIGEST}",
            "sourceRunId": 123, "sourceRunAttempt": 2,
            "applicationVersion": "0.28.0-SNAPSHOT", "migrationVersion": "20261005.120000",
            "outcome": "failure", "phase": "database-migration",
            "unexpectedPrivateLog": "test-only-credential",
        }
        summary = policy.receipt_summary(receipt, REVISION, DIGEST, "123", "2")
        self.assertIn("**failure**", summary)
        self.assertNotIn("test-only-credential", summary)
        for field, value in (("image", "other"), ("applicationVersion", "version\n`injection`"),
                             ("outcome", "success")):
            with self.subTest(field=field), self.assertRaises(policy.Refused):
                policy.receipt_summary({**receipt, field: value}, REVISION, DIGEST, "123", "2")

    def test_successful_main_publication_and_dispatch_only_configuration(self):
        _, api = api_fixture()
        policy.verify_environment(api)
        run, security_id = policy.verify_trusted_main(api, REVISION, DIGEST, "123", "2")
        self.assertEqual(security_id, 456)
        policy.verify_publication(api, run, REVISION, DIGEST)

    def test_untrusted_failed_missing_and_stale_runs_are_refused(self):
        mutations = (
            ("event", "pull_request"), ("head_branch", "feature"),
            ("head_sha", "d" * 40), ("path", ".github/workflows/other.yml"),
            ("head_repository", {"full_name": "attacker/fork"}),
            ("status", "in_progress"), ("conclusion", "cancelled"), ("run_attempt", 3),
        )
        for key, value in mutations:
            with self.subTest(key=key):
                values, api = api_fixture()
                values["/actions/runs/123"][key] = value
                with self.assertRaises(policy.Refused):
                    policy.verify_trusted_main(api, REVISION, DIGEST, "123", "2")
        for name in ("Required quality gate", "Publish immutable application image"):
            values, api = api_fixture()
            values["/actions/runs/123/jobs?filter=latest&per_page=100"]["jobs"] = [
                {"name": name, "conclusion": "failure"},
            ]
            with self.assertRaises(policy.Refused):
                policy.verify_trusted_main(api, REVISION, DIGEST, "123", "2")

    def test_current_main_ancestry_and_latest_security_are_required(self):
        for key in ("comparison", "security-absent", "security-failed"):
            with self.subTest(key=key):
                values, api = api_fixture()
                if key == "comparison":
                    values[f"/compare/{REVISION}...main"]["merge_base_commit"]["sha"] = "d" * 40
                elif key == "security-absent":
                    values[f"/actions/workflows/security.yml/runs?head_sha={REVISION}&branch=main&event=push&per_page=100"]["workflow_runs"] = []
                else:
                    values["/actions/runs/456"]["conclusion"] = "failure"
                with self.assertRaises(policy.Refused):
                    policy.verify_trusted_main(api, REVISION, DIGEST, "123", "2")

    def test_publication_digest_expiry_and_run_attempt_binding(self):
        values, api = api_fixture()
        with self.assertRaises(policy.Refused):
            policy.verify_publication(api, run_record(), REVISION, "sha256:" + "d" * 64)
        for key, value in (("expired", True), ("created_at", "2026-10-04T10:00:00Z")):
            with self.subTest(key=key):
                values["/actions/runs/123/artifacts?per_page=100"]["artifacts"][0][key] = value
                with self.assertRaises(policy.Refused):
                    policy.verify_publication(api, run_record(), REVISION, DIGEST)

    def test_second_approval_bypass_and_extra_branch_or_tag_policies_are_refused(self):
        for rule in ("required_reviewers", "wait_timer", "custom_deployment_protection_rule", "unknown"):
            values, api = api_fixture()
            values["/environments/dev"]["protection_rules"].append({"type": rule})
            with self.subTest(rule=rule), self.assertRaises(policy.Refused):
                policy.verify_environment(api)
        values, api = api_fixture()
        values["/environments/dev"]["can_admins_bypass"] = True
        with self.assertRaises(policy.Refused):
            policy.verify_environment(api)
        values, api = api_fixture()
        values["/environments/dev/deployment-branch-policies?per_page=100"]["total_count"] = 2
        with self.assertRaises(policy.Refused):
            policy.verify_environment(api)
        for branch in ({"name": "main", "type": "tag"}, {"name": "*", "type": "branch"}):
            values, api = api_fixture()
            values["/environments/dev/deployment-branch-policies?per_page=100"]["branch_policies"] = [branch]
            with self.subTest(branch=branch), self.assertRaises(policy.Refused):
                policy.verify_environment(api)
        values, api = api_fixture()
        values["/environments/dev"]["deployment_branch_policy"] = None
        with self.assertRaises(policy.Refused):
            policy.verify_environment(api)

    def test_discovery_derives_the_exact_sha_run_current_attempt_and_digest(self):
        _, api = api_fixture()
        result = policy.discover_promotion(api, REVISION)
        self.assertEqual(result, {"source_revision": REVISION, "source_run_id": "123",
                                 "source_run_attempt": "2", "image_digest": DIGEST, "securityRunId": 456})

    def test_discovery_never_selects_another_sha_or_ambiguous_or_missing_run(self):
        path = f"/actions/workflows/build-and-verify.yml/runs?head_sha={REVISION}&branch=main&event=push&per_page=100"
        for records in ([], [run_record(), run_record(run_id=124)],
                        [run_record(), {**run_record(run_id=124), "conclusion": "failure"}]):
            values, api = api_fixture()
            values[path] = {"total_count": len(records), "workflow_runs": records}
            with self.subTest(records=len(records)), self.assertRaises(policy.Refused):
                policy.discover_promotion(api, REVISION)
        values, api = api_fixture()
        values[path]["total_count"] = 101
        with self.assertRaises(policy.Refused):
            policy.discover_promotion(api, REVISION)
        for key, value in (("head_sha", "d" * 40), ("id", 124), ("event", "pull_request"),
                           ("head_branch", "feature"), ("conclusion", "failure"), ("status", "queued")):
            values, api = api_fixture()
            values["/actions/runs/123"][key] = value
            with self.subTest(key=key), self.assertRaises(policy.Refused):
                policy.discover_promotion(api, REVISION)

    def test_discovery_refuses_missing_expired_duplicate_or_old_attempt_publication(self):
        path = "/actions/runs/123/artifacts?per_page=100"
        for mutation in ("missing", "expired", "duplicate", "old-attempt", "truncated"):
            values, api = api_fixture()
            artifact = values[path]["artifacts"][0]
            if mutation == "missing":
                values[path] = {"total_count": 0, "artifacts": []}
            elif mutation == "expired":
                artifact["expired"] = True
            elif mutation == "duplicate":
                values[path]["artifacts"].append({**artifact, "id": 790})
                values[path]["total_count"] = 2
            elif mutation == "old-attempt":
                artifact["created_at"] = "2026-10-04T10:00:00Z"
            else:
                values[path]["total_count"] = 101
            with self.subTest(mutation=mutation), self.assertRaises(policy.Refused):
                policy.discover_promotion(api, REVISION)

    def test_discovery_refuses_mutable_mismatched_or_ambiguous_archive_records(self):
        valid_tag = f"tag={policy.IMAGE_REPOSITORY}:{REVISION}\n"
        valid_digest = f"digest={policy.IMAGE_REPOSITORY}@{DIGEST}\n"
        records = (valid_tag, valid_tag + valid_digest * 2,
                   valid_tag + f"digest={policy.IMAGE_REPOSITORY}:latest\n",
                   valid_tag + valid_digest.replace(policy.IMAGE_REPOSITORY, "ghcr.io/other/image"),
                   valid_tag.replace(REVISION, "d" * 40) + valid_digest)
        for record in records:
            values, api = api_fixture()
            bundle = io.BytesIO()
            with zipfile.ZipFile(bundle, "w") as archive:
                archive.writestr("published-image.txt", record)
            values["/actions/artifacts/789/zip"] = bundle.getvalue()
            with self.subTest(record=record), self.assertRaises(policy.Refused):
                policy.discover_promotion(api, REVISION)

    def test_discovery_refuses_failed_security_and_attempt_changed_during_download(self):
        values, api = api_fixture()
        values["/actions/runs/456"]["conclusion"] = "failure"
        with self.assertRaises(policy.Refused):
            policy.discover_promotion(api, REVISION)
        values, api = api_fixture()
        original = api.request
        def request(path, **kwargs):
            if path == "/actions/artifacts/789/zip":
                values["/actions/runs/123"]["run_attempt"] = 3
            return original(path, **kwargs)
        api.request = request
        with self.assertRaisesRegex(policy.Refused, "stale"):
            policy.discover_promotion(api, REVISION)

    def test_discovery_cli_emits_bound_outputs_only_after_all_checks(self):
        values, api = api_fixture()
        with tempfile.TemporaryDirectory() as temporary:
            output = Path(temporary) / "outputs"
            argv = ["promotion", "--discover", "--revision", REVISION]
            with patch.object(policy.sys, "argv", argv), patch.object(policy, "GitHub", return_value=api), \
                    patch.dict(os.environ, {"GITHUB_OUTPUT": str(output)}), contextlib.redirect_stdout(io.StringIO()):
                policy.main()
                self.assertEqual(dict(line.split("=", 1) for line in output.read_text().splitlines()), {
                    "source_revision": REVISION, "image_digest": DIGEST,
                    "source_run_id": "123", "source_run_attempt": "2",
                })
                output.unlink()
                values["/environments/dev"]["protection_rules"].append({"type": "required_reviewers"})
                with self.assertRaises(policy.Refused):
                    policy.main()
                self.assertFalse(output.exists())
            for flag, value in (("--digest", DIGEST), ("--run-id", "123"), ("--attempt", "2")):
                with patch.object(policy.sys, "argv", argv + [flag, value]), self.assertRaises(policy.Refused):
                    policy.main()

    def test_preconnect_recheck_cannot_reselect_a_changed_tuple_or_ambiguous_run(self):
        for mutation in ("digest", "run", "attempt", "new-candidate"):
            values, api = api_fixture()
            digest, run_id, attempt = DIGEST, "123", "2"
            if mutation == "digest":
                digest = "sha256:" + "d" * 64
            elif mutation == "run":
                run_id = "124"
            elif mutation == "attempt":
                attempt = "1"
            else:
                path = f"/actions/workflows/build-and-verify.yml/runs?head_sha={REVISION}&branch=main&event=push&per_page=100"
                values[path] = {"total_count": 2, "workflow_runs": [run_record(), run_record(run_id=124)]}
            argv = ["promotion", "--revision", REVISION, "--digest", digest,
                    "--run-id", run_id, "--attempt", attempt]
            with self.subTest(mutation=mutation), patch.object(policy.sys, "argv", argv), \
                    patch.object(policy, "GitHub", return_value=api), self.assertRaises(policy.Refused):
                policy.main()

    def test_preconnect_recheck_accepts_the_unchanged_derived_tuple(self):
        _, api = api_fixture()
        stdout = io.StringIO()
        argv = ["promotion", "--revision", REVISION, "--digest", DIGEST,
                "--run-id", "123", "--attempt", "2"]
        with patch.object(policy.sys, "argv", argv), patch.object(policy, "GitHub", return_value=api), \
                patch.dict(os.environ, {"GITHUB_OUTPUT": ""}), contextlib.redirect_stdout(stdout):
            policy.main()
        result = json.loads(stdout.getvalue())
        self.assertEqual((result["source_revision"], result["image_digest"], result["source_run_id"],
                          result["source_run_attempt"]), (REVISION, DIGEST, "123", "2"))

    def test_discovery_waits_for_running_main_ci_then_continues(self):
        values, api = api_fixture()
        build = f"/actions/workflows/build-and-verify.yml/runs?head_sha={REVISION}&branch=main&event=push&per_page=100"
        security = f"/actions/workflows/security.yml/runs?head_sha={REVISION}&branch=main&event=push&per_page=100"
        finished = copy.deepcopy(values[build]), copy.deepcopy(values[security])
        values[build] = {"total_count": 0, "workflow_runs": []}
        values[security]["workflow_runs"][0]["status"] = "in_progress"
        sleeps = []
        def sleep(seconds):
            sleeps.append(seconds)
            if len(sleeps) == 2:
                values[build], values[security] = copy.deepcopy(finished[0]), copy.deepcopy(finished[1])
        with contextlib.redirect_stderr(io.StringIO()):
            policy.wait_for_main_ci(api, REVISION, clock=lambda: 0, sleep=sleep)
        self.assertEqual(sleeps, [policy.CI_POLL_SECONDS] * 2)

    def test_discovery_refuses_failed_main_ci_and_bounds_the_wait(self):
        values, api = api_fixture()
        security = f"/actions/workflows/security.yml/runs?head_sha={REVISION}&branch=main&event=push&per_page=100"
        values[security]["workflow_runs"][0]["conclusion"] = "failure"
        with self.assertRaisesRegex(policy.Refused, "security.yml finished without success"):
            policy.wait_for_main_ci(api, REVISION, sleep=self.fail)
        values[security]["workflow_runs"][0].update(status="queued", conclusion=None)
        ticks = iter(range(0, 10000, 1000))
        with self.assertRaisesRegex(policy.Refused, "did not finish within 90 minutes: security.yml"), \
                contextlib.redirect_stderr(io.StringIO()):
            policy.wait_for_main_ci(api, REVISION, clock=lambda: next(ticks), sleep=lambda _seconds: None)

    def test_artifact_redirect_never_forwards_the_workflow_token(self):
        opener = Mock()
        opener.open.side_effect = urllib.error.HTTPError(
            policy.API_ROOT, 302, "", {"Location": "https://storage.example/signed"}, None,
        )
        response = io.BytesIO(b"publication")
        with patch.object(policy.urllib.request, "build_opener", return_value=opener), \
                patch.object(policy.urllib.request, "urlopen", return_value=response) as storage:
            self.assertEqual(policy.GitHub("test-only-token").request("/actions/artifacts/1/zip", archive=True), b"publication")
        self.assertEqual(opener.open.call_args.args[0].get_header("Authorization"), "Bearer test-only-token")
        self.assertEqual(storage.call_args.args, ("https://storage.example/signed",))


class FastEvidenceTests(unittest.TestCase):
    QUALITY_BASELINE = ("Detect affected CI areas", "AMD64 application image", "Publish immutable application image")
    SECURITY_BASELINE = ("Detect affected security areas", "Secret scan")

    def fixture(self, quality=QUALITY_BASELINE, security=SECURITY_BASELINE):
        values, api = api_fixture()
        for run_id, names in ((123, (*quality, "Required quality gate")), (456, (*security, "Required security gate"))):
            values[f"/actions/runs/{run_id}"].update(status="in_progress", conclusion=None)
            values[f"/actions/runs/{run_id}/jobs?filter=latest&per_page=100"] = {
                "total_count": len(names),
                "jobs": [{"name": name, "status": "completed", "conclusion": "success"} for name in names],
            }
        return values, api

    def test_release_failures_do_not_block_private_dev_and_cannot_qualify_production(self):
        values, api = self.fixture()
        for result in ("failure", "skipped", "cancelled"):
            with self.subTest(result=result):
                values["/actions/runs/123"].update(status="completed", conclusion="failure")
                values["/actions/runs/456"].update(status="completed", conclusion="failure")
                for run_id, name in ((123, "Required quality gate"), (456, "Required security gate")):
                    jobs = values[f"/actions/runs/{run_id}/jobs?filter=latest&per_page=100"]["jobs"]
                    next(j for j in jobs if j["name"] == name)["conclusion"] = result
                promotion = policy.fast_promotion(api, REVISION, (self.QUALITY_BASELINE, self.SECURITY_BASELINE))
                self.assertEqual(promotion["image_digest"], DIGEST)
                with self.assertRaises(policy.Refused):
                    release.resolve(api, REVISION)

    def test_risky_changes_require_their_actual_jobs_and_reject_skipped_checks(self):
        examples = {
            "docs/architecture/api/openapi.yaml": "Documentation and API contracts",
            "backend/src/main/resources/db/migration/V1__example.sql": "Fresh PostgreSQL 18 migration",
            "backend/src/main/java/com/videogameplatform/identity/adapter/web/Example.java":
                "Real Keycloak OIDC BFF compatibility (core)",
            "pom.xml": "Java backend, architecture and PostgreSQL integration",
            "Dockerfile": "AMD64 application image",
            "deploy/private-dev/grafana/example.yaml": "Private-dev native Telegram routing against isolated mock",
        }
        for path, required in examples.items():
            classify = subprocess.run([str(ROOT / "scripts/detect-ci-changes.sh"), "--paths-from-stdin"],
                                      input=path, capture_output=True, check=True, text=True)
            with patch.object(policy.subprocess, "run", return_value=classify):
                quality, security = policy.fast_requirements("b" * 40, REVISION)
            self.assertIn(required, quality)
            for result in ("failure", "cancelled", "skipped"):
                with self.subTest(path=path, result=result):
                    values, api = self.fixture(quality, security)
                    jobs = values["/actions/runs/123/jobs?filter=latest&per_page=100"]["jobs"]
                    next(j for j in jobs if j["name"] == required)["conclusion"] = result
                    with self.assertRaisesRegex(policy.Refused, re.escape(required)):
                        policy.fast_promotion(api, REVISION, (quality, security))

    def test_every_required_check_is_a_real_workflow_job(self):
        # A misnamed check stays absent until CI completes and then refuses the promotion.
        for workflow, mapping, always in (
            ("build-and-verify.yml", policy.FAST_QUALITY,
             (*self.QUALITY_BASELINE, "Secret scan before application publication")),
            ("security.yml", policy.FAST_SECURITY, self.SECURITY_BASELINE),
        ):
            source = (ROOT / ".github/workflows" / workflow).read_text(encoding="utf-8")
            names = set()
            for job in re.split(r"(?m)^  (?=[a-z][a-z0-9-]*:$)", source.split("\njobs:\n", 1)[1]):
                name = re.search(r"(?m)^    name: (.+)$", job)
                if name is None:
                    continue
                if "${{ matrix.leg }}" in name[1]:
                    legs = re.search(r"(?m)^        leg: \[(.+)\]$", job)[1].split(", ")
                    names.update(name[1].replace("${{ matrix.leg }}", leg) for leg in legs)
                else:
                    names.add(name[1])
            for gate in (*always, *(gate for gates in mapping.values() for gate in gates)):
                with self.subTest(workflow=workflow, gate=gate):
                    self.assertIn(gate, names)

    def test_unknown_and_workflow_paths_require_full_ci(self):
        for path in ("unclassified/data.txt", ".github/actions/scan-source-secrets/action.yml"):
            classified = subprocess.run([str(ROOT / "scripts/detect-ci-changes.sh"), "--paths-from-stdin"],
                                         input=path, capture_output=True, check=True, text=True)
            with self.subTest(path=path), patch.object(policy.subprocess, "run", return_value=classified):
                self.assertIsNone(policy.fast_requirements("b" * 40, REVISION))

    def test_stale_rerun_cancelled_run_expired_artifact_and_duplicate_run_are_refused(self):
        path = f"/actions/workflows/build-and-verify.yml/runs?head_sha={REVISION}&branch=main&event=push&per_page=100"
        for mutation in (lambda values: values["/actions/runs/123"].update(run_attempt=3),
                         lambda values: values["/actions/runs/456"].update(run_attempt=3),
                         lambda values: values["/actions/runs/123"].update(conclusion="cancelled"),
                         lambda values: values["/actions/runs/123/artifacts?per_page=100"]["artifacts"][0].update(expired=True),
                         lambda values: values[path].update(total_count=2)):
            with self.subTest(mutation=mutation):
                values, api = self.fixture()
                mutation(values)
                with self.assertRaises(policy.Refused):
                    policy.fast_promotion(api, REVISION, (self.QUALITY_BASELINE, self.SECURITY_BASELINE),
                                          expected_build=("123", "2"), expected_security=("456", "2"))

    def test_release_only_rerun_reuses_the_application_digest_if_image_build_did_not_change(self):
        values, api = self.fixture()
        run = values["/actions/runs/123"]
        run["run_started_at"] = "2026-10-05T11:00:00Z"
        jobs = values["/actions/runs/123/jobs?filter=latest&per_page=100"]["jobs"]
        next(job for job in jobs if job["name"] == "AMD64 application image")["completed_at"] = "2026-10-05T10:28:00Z"
        next(job for job in jobs if job["name"] == "Publish immutable application image")["started_at"] = "2026-10-05T10:29:00Z"
        self.assertEqual(policy.verify_publication(api, run, REVISION), DIGEST)
        next(job for job in jobs if job["name"] == "AMD64 application image")["completed_at"] = "2026-10-05T11:02:00Z"
        with self.assertRaises(policy.Refused):
            policy.verify_publication(api, run, REVISION)

    def test_previous_dispatch_requires_a_proven_ancestor_before_fast_admission(self):
        _, api = api_fixture()
        previous = {**run_record("deploy-private-dev.yml"), "event": "workflow_dispatch", "head_sha": "b" * 40,
                    "actor": {"login": "rubhern"}, "triggering_actor": {"login": "rubhern"}}
        job = {"name": "Owner-approved private-dev application promotion", "conclusion": "success"}
        api.request = Mock(side_effect=lambda path: {"total_count": 1, "jobs": [job]} if "/jobs?" in path else
                           {"workflow_runs": [previous]})
        with patch.object(policy, "git_result", side_effect=[
                Mock(returncode=0), Mock(returncode=0, stdout=policy.FAST_BASE)]):
            self.assertEqual(policy.last_deployed_base(api, REVISION), previous["head_sha"])
        with patch.object(policy, "git_result", return_value=Mock(returncode=1)):
            with self.assertRaisesRegex(policy.Refused, "predates or diverges"):
                policy.last_deployed_base(api, REVISION)

    def test_baseline_refuses_out_of_order_promotion_and_running_image_drift(self):
        baseline = "b" * 40
        self.assertEqual(host.parse_command(f"{COMMAND} {baseline}"), (REVISION, DIGEST, "123", "2", baseline))
        with patch.object(host, "git", return_value=REVISION), patch.object(host.subprocess, "run") as docker:
            with self.assertRaisesRegex(policy.Refused, "checkout changed"):
                host.verify_deployed_base(baseline)
            docker.assert_not_called()
        with patch.object(host, "git", return_value=baseline), patch.object(host.subprocess, "run") as docker:
            docker.side_effect = [Mock(stdout="container\n"), Mock(stdout=REVISION)]
            with self.assertRaisesRegex(policy.Refused, "application changed"):
                host.verify_deployed_base(baseline)
            self.assertEqual(docker.call_count, 2)


class WorkflowTests(unittest.TestCase):
    def test_dispatch_has_only_full_ci_fallback_and_both_jobs_require_main_and_owner(self):
        workflow = (ROOT / ".github/workflows/deploy-private-dev.yml").read_text()
        trigger = workflow.split("\non:\n", 1)[1].split("\npermissions:", 1)[0]
        self.assertEqual(re.findall(r"^      (\w+):$", trigger, re.M), ["full_ci"])
        self.assertIn("type: boolean", trigger)
        self.assertIn("default: false", trigger)
        for job in ("verify", "promote"):
            section = workflow.split(f"\n  {job}:\n", 1)[1]
            section = re.split(r"\n  [a-z]+:\n", section, maxsplit=1)[0]
            self.assertIn("github.ref == 'refs/heads/main'", section)
            self.assertIn("github.actor == 'rubhern'", section)
            self.assertIn("github.triggering_actor == 'rubhern'", section)
            self.assertIn("ref: ${{ github.sha }}", section)

    def test_only_verified_dispatch_outputs_reach_the_environment_and_host(self):
        workflow = (ROOT / ".github/workflows/deploy-private-dev.yml").read_text()
        verify, promote = workflow.split("\n  promote:\n", 1)
        self.assertIn("SOURCE_REVISION: ${{ github.sha }}", verify)
        self.assertIn('--discover --revision "$SOURCE_REVISION"', verify)
        self.assertNotIn("secrets.", verify)
        self.assertNotIn("environment:", verify)
        self.assertEqual(re.findall(r"inputs\.(\w+)", workflow), ["full_ci"])
        self.assertIn("needs: verify", promote)
        self.assertIn("environment:\n      name: dev", promote)
        for key in ("source_revision", "image_digest", "source_run_id", "source_run_attempt"):
            self.assertIn(f"{key}: ${{{{ steps.verify.outputs.{key} }}}}", verify)
            self.assertEqual(promote.count('${{ needs.verify.outputs.' + key + ' }}'), 3)
        self.assertLess(promote.index('python3 scripts/private_dev_promotion.py'), promote.index('secrets.PRIVATE_DEV_SSH_KEY'))
        self.assertIn('tags: tag:vgp-deploy', promote)
        self.assertIn('StrictHostKeyChecking=yes', promote)
        self.assertIn('"vgp-deploy@$DEPLOY_HOST"', promote)
        self.assertIn('"promote $SOURCE_REVISION $IMAGE_DIGEST $SOURCE_RUN_ID $SOURCE_RUN_ATTEMPT"', promote)
        self.assertIn('command+=" $DEPLOYMENT_BASE"', promote)
        self.assertLess(promote.index('--deployment-base'), promote.index('secrets.PRIVATE_DEV_SSH_KEY'))
        self.assertNotIn("contract", workflow.lower())


class HostTests(unittest.TestCase):
    def test_a_different_runtime_project_is_refused(self):
        configuration = Mock()
        with patch.object(host, "RUNTIME_ENV", configuration):
            configuration.read_text.return_value = "COMPOSE_PROJECT_NAME=another-project\n"
            with self.assertRaises(policy.Refused):
                host.verify_runtime_project()
            configuration.read_text.return_value = "COMPOSE_PROJECT_NAME=videogame-platform-dev\n"
            host.verify_runtime_project()

    def test_forced_entry_point_rejects_a_non_installed_invocation_before_loading_repository_code(self):
        result = subprocess.run(
            ["/usr/bin/python3", "-I", str(ROOT / "deploy/private-dev/bin/promote-private-dev")],
            env={"PATH": "/usr/bin:/bin", "SUDO_USER": "vgp-deploy", "SSH_ORIGINAL_COMMAND": COMMAND},
            text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False,
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(result.stdout, "")

    def test_installed_checkout_follows_the_promoted_main_commit(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            def git(cwd, *args):
                return subprocess.check_output(["git", *args], cwd=cwd, env=environment).decode().strip()
            environment = {"PATH": "/usr/bin:/bin", "HOME": str(root), "GIT_CONFIG_NOSYSTEM": "1",
                           "GIT_AUTHOR_NAME": "Fixture", "GIT_AUTHOR_EMAIL": "fixture@example.invalid",
                           "GIT_COMMITTER_NAME": "Fixture", "GIT_COMMITTER_EMAIL": "fixture@example.invalid"}
            origin = root / "origin"
            origin.mkdir()
            git(origin, "init", "-q", "-b", "main")
            (origin / "compose.yaml").write_text("first", encoding="utf-8")
            git(origin, "add", ".")
            git(origin, "commit", "-qm", "first")
            first = git(origin, "rev-parse", "HEAD")
            installed = root / "installed"
            git(root, "clone", "-q", str(origin), str(installed))
            git(installed, "checkout", "-q", "--detach", first)
            (origin / "compose.yaml").write_text("second", encoding="utf-8")
            git(origin, "commit", "-qam", "second")
            second = git(origin, "rev-parse", "HEAD")
            git(origin, "checkout", "-q", "-b", "unmerged")
            (origin / "compose.yaml").write_text("unmerged", encoding="utf-8")
            git(origin, "commit", "-qam", "unmerged")
            unmerged = git(origin, "rev-parse", "HEAD")
            git(installed, "fetch", "-q", "origin", "unmerged")
            # A hand edit on the host is discarded instead of blocking the promotion.
            (installed / "compose.yaml").write_text("hand edit", encoding="utf-8")
            with patch.object(host, "REPOSITORY_ROOT", installed), \
                    patch.object(host, "LOCK_FILE", root / "deployment.lock"), \
                    patch.dict(host.SAFE_ENV, {"HOME": str(root)}), \
                    contextlib.redirect_stderr(io.StringIO()) as messages:
                host.install_revision(second)
                self.assertEqual(git(installed, "rev-parse", "HEAD"), second)
                self.assertEqual((installed / "compose.yaml").read_text(encoding="utf-8"), "second")
                self.assertIn("Discarding local edits", messages.getvalue())
                with self.assertRaisesRegex(policy.Refused, "not on origin/main"):
                    host.install_revision(unmerged)
                self.assertEqual(git(installed, "rev-parse", "HEAD"), second)
                with (root / "deployment.lock").open("a") as held:
                    host.fcntl.flock(held, host.fcntl.LOCK_EX)
                    with self.assertRaisesRegex(policy.Refused, "Another private-dev deployment"):
                        host.install_revision(first)

    def test_shell_scp_injection_and_arbitrary_arguments_are_refused(self):
        for command in ("sh", "scp -t /tmp", COMMAND + "; id", COMMAND + " extra",
                        COMMAND.replace(REVISION, "$(id)"), COMMAND.replace(DIGEST, "latest")):
            with self.subTest(command=command), self.assertRaises((policy.Refused, ValueError)):
                host.parse_command(command)
        self.assertEqual(host.parse_command(COMMAND), (REVISION, DIGEST, "123", "2"))
        with self.assertRaises(policy.Refused):
            host.parse_command(f"promote {REVISION} {DIGEST} {'c' * 64} 123 2")

    def test_success_and_failure_keep_logs_private_and_return_original_evidence(self):
        for code, outcome, phase in ((0, "success", "complete"), (42, "failure", "database-migration")):
            with self.subTest(outcome=outcome), tempfile.TemporaryDirectory() as temporary:
                root = Path(temporary)
                def fake_deploy(arguments, **kwargs):
                    self.assertEqual(arguments[0], str(host.REPOSITORY_ROOT / "deploy/private-dev/bin/deploy-private-dev"))
                    self.assertEqual(kwargs["env"], host.SAFE_ENV)
                    kwargs["stdout"].write("test-only-credential\n")
                    directory = Path(arguments[-1])
                    (directory / "evidence.json").write_text(json.dumps({
                        "sourceRevision": REVISION, "image": f"{policy.IMAGE_REPOSITORY}@{DIGEST}",
                        "applicationVersion": "0.28.0-SNAPSHOT", "migrationVersion": "20261005.120000",
                        "outcome": outcome, "phase": phase,
                    }), encoding="utf-8")
                    return subprocess.CompletedProcess(arguments, code)
                stdout = io.StringIO()
                with patch.object(host.socket, "gethostname", return_value="vgpdev"), \
                        patch.object(host, "verify_installation"), \
                        patch.object(host, "install_revision") as install, \
                        patch.object(host, "verify_runtime_project"), \
                        patch.object(host, "EVIDENCE_ROOT", root), \
                        patch.object(host.subprocess, "run", side_effect=fake_deploy), \
                        contextlib.redirect_stdout(stdout):
                    self.assertEqual(host.promote(COMMAND), 0 if code == 0 else 1)
                install.assert_called_once_with(REVISION)
                receipt = json.loads(stdout.getvalue())
                self.assertEqual((receipt["outcome"], receipt["phase"]), (outcome, phase))
                self.assertNotIn("test-only-credential", stdout.getvalue())
                self.assertEqual(json.loads(Path(receipt["evidencePath"]).read_text())["outcome"], outcome)
                log = next(root.glob("*/deployment.log"))
                self.assertEqual(log.stat().st_mode & 0o777, 0o640)


if __name__ == "__main__":
    unittest.main()
