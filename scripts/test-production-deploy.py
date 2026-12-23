#!/usr/bin/env python3
"""Production admission, serialization, interruption and secret-boundary tests; no VPS."""
import contextlib
import copy
import json
import io
import zipfile
import os
from pathlib import Path
import socket
import subprocess
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import patch, MagicMock

import production_deploy as deploy
import production_recovery_executor as executor

SHA = 'a' * 40
IMAGES = {name: repo + '@sha256:' + 'b' * 64 for name, repo in deploy.integration.REPOSITORIES.items()}
PREFLIGHT = {'kind': 'recovery-ready', 'outcome': 'success', 'nonce': 'f'*64, 'primaryFingerprint': 'A'*40,
             'tmpfsFreeBytes': 10**10, 'diskFreeBytes': 10**10}
BACKUP = 'c' * 32


class Api:
    def __init__(self):
        self.run = {'head_sha': SHA, 'head_branch': 'main', 'path': deploy.WORKFLOW, 'event': 'workflow_dispatch',
                    'head_repository': {'full_name': deploy.trust.REPOSITORY}, 'actor': {'login': 'rubhern'},
                    'triggering_actor': {'login': 'rubhern'}, 'status': 'in_progress', 'run_attempt': 1, 'run_started_at': '2026-11-08T10:00:00Z'}
        self.policy = {'can_admins_bypass': False,
                       'protection_rules': [{'type': 'required_reviewers', 'prevent_self_review': False,
                                             'reviewers': [{'type': 'User', 'reviewer': {'login': 'rubhern'}}]}],
                       'deployment_branch_policy': {'protected_branches': False, 'custom_branch_policies': True}}
        self.branches = {'total_count': 1, 'branch_policies': [{'name': 'main', 'type': 'branch'}]}
        self.reviews = [{'state': 'approved', 'user': {'login': 'rubhern'}, 'environments': [{'name': 'production'}, {'name': 'production-recovery'}]}]

    def request(self, path):
        if path.endswith('/approvals'):
            return self.reviews
        if 'deployment-branch-policies' in path:
            return self.branches
        if path in ('/environments/production', '/environments/production-recovery'):
            return self.policy
        return self.run


class AdmissionTests(unittest.TestCase):
    def test_command_rejects_injection_and_retries(self):
        for value in (f'deploy {SHA} 1 2', f'deploy {SHA} 1 1; id', f'--host deploy {SHA} 1 1',
                      f'deploy main 1 1', f'deploy {SHA} 01 1', f'resume {SHA} 1 1', f'deploy {SHA} 1 1\n'):
            with self.subTest(value=value), self.assertRaises(deploy.trust.Refused):
                deploy.identity(value)

    def test_approval_and_all_publications_required(self):
        api = Api()
        with patch.object(deploy.integration, 'resolve', return_value={'images': IMAGES}) as resolve:
            self.assertEqual(deploy.admission(api, SHA, '123', '1', host=True)['images'], IMAGES)
            resolve.assert_called_once_with(api, SHA)
            api.reviews = []
            with self.assertRaises(deploy.trust.Refused):
                deploy.admission(api, SHA, '123', '1', host=True)
            self.assertEqual(resolve.call_count, 1)

    def test_runner_waits_for_both_approvals_in_either_order(self):
        for first in ('production', 'production-recovery'):
            with self.subTest(first=first):
                api = Api()
                api.run['status'] = 'waiting'
                both = api.reviews
                api.reviews = [{**both[0], 'environments': [{'name': first}]}]
                with self.assertRaises(deploy.trust.Refused):
                    deploy.dispatch(api, SHA, '123', '1')
                delays = []

                def advance(seconds):
                    delays.append(seconds)
                    api.run['status'] = 'in_progress'
                    if len(delays) == 2:
                        api.reviews = both

                deploy.wait_for_approvals(api, SHA, '123', '1', clock=lambda: sum(delays), sleep=advance)
                self.assertEqual(delays, [5, 5])

    def test_approval_wait_is_bounded_and_rejects_completed_runs(self):
        api = Api()
        api.run['status'] = 'waiting'
        delays = []
        with self.assertRaisesRegex(deploy.trust.Refused, 'within ten minutes'):
            deploy.wait_for_approvals(api, SHA, '123', '1', clock=lambda: sum(delays), sleep=delays.append)
        self.assertEqual(sum(delays), 600)
        api.run['status'] = 'completed'
        with self.assertRaises(deploy.trust.Refused):
            deploy.wait_for_approvals(api, SHA, '123', '1', sleep=self.fail)

    def test_untrusted_dispatches_refuse(self):
        for key, value in {'head_sha': 'b'*40, 'head_branch': 'dev', 'path': 'other.yml', 'event': 'push',
                           'actor': {'login': 'other'}, 'triggering_actor': {'login': 'other'},
                           'status': 'completed', 'run_attempt': 2,
                           'head_repository': {'full_name': 'other/fork'}}.items():
            api = Api()
            api.run[key] = value
            with self.subTest(key=key), self.assertRaises(deploy.trust.Refused):
                deploy.dispatch(api, SHA, '123', '1')

    def test_protection_cannot_be_bypassed(self):
        for mutation in ('bypass', 'reviewer', 'self-review', 'branch', 'tag', 'extra'):
            api = Api()
            if mutation == 'bypass': api.policy['can_admins_bypass'] = True
            if mutation == 'reviewer': api.policy['protection_rules'] = []
            if mutation == 'self-review': api.policy['protection_rules'][0]['prevent_self_review'] = True
            if mutation == 'branch': api.branches['branch_policies'][0]['name'] = '*'
            if mutation == 'tag': api.branches['branch_policies'][0]['type'] = 'tag'
            if mutation == 'extra': api.policy['protection_rules'].append({'type': 'custom_deployment_protection_rule'})
            with self.subTest(mutation=mutation), self.assertRaises(deploy.trust.Refused):
                deploy.environment(api)

    def test_peer_must_have_production_tag(self):
        config = {'sourceTag': 'tag:gameometro-production-deploy'}
        with patch.dict(os.environ, {'SSH_CONNECTION': '100.1.2.3 4000 100.4.5.6 22'}):
            for tags in ([], ['tag:vgp-deploy']):
                with patch.object(deploy, 'invoke', return_value=json.dumps({'Node': {'Tags': tags}})), self.assertRaises(deploy.trust.Refused):
                    deploy.peer(config)


class ExportTests(unittest.TestCase):
    def test_real_git_export_excludes_agent_symlinks_and_refuses_cached_drift(self):
        repository = Path(__file__).resolve().parents[1]
        revision = subprocess.check_output(['git', '-C', str(repository), 'rev-parse', 'HEAD'], text=True).strip()
        listing = subprocess.check_output(['git', '-C', str(repository), 'ls-tree', '-rl', revision], text=True)
        entries = []
        for line in listing.splitlines():
            header, name = line.split('\t', 1)
            mode, kind, sha, size = header.split()
            entries.append({'path': name, 'mode': mode, 'type': kind, 'sha': sha, 'size': int(size)})
        tree = {'truncated': False, 'tree': entries}
        with tempfile.TemporaryDirectory() as name:
            destination = Path(name)/'source'
            deploy.materialize(repository, revision, tree, destination)
            self.assertTrue((destination/'scripts/private_production_upgrade.py').is_file())
            self.assertFalse((destination/'.claude').exists())
            deploy.materialize(repository, revision, tree, destination)
            (destination/'scripts/private_production_upgrade.py').write_text('untrusted modification')
            with self.assertRaises(deploy.trust.Refused): deploy.materialize(repository, revision, tree, destination)


class EvidenceTests(unittest.TestCase):
    def fixture(self, kind='result'):
        api = Api()
        value = {'revision': SHA, 'runId': '123', 'attempt': '1'}
        stream = io.BytesIO()
        with zipfile.ZipFile(stream, 'w') as bundle:
            bundle.writestr(deploy.evidence.NAMES[kind], json.dumps(value))
        job = {'name': deploy.evidence.RECOVERY_JOB, 'status': 'completed', 'conclusion': 'success'}
        artifact = {'name': deploy.evidence.artifact_name(kind, '123', '1'), 'id': 10, 'expired': False,
                    'created_at': '2026-11-08T10:01:00Z'}
        def request(path, archive=False):
            if archive: return stream.getvalue()
            if '/jobs?' in path: return {'total_count': 1, 'jobs': [job]}
            if '/artifacts?' in path: return {'total_count': 1, 'artifacts': [artifact]}
            return api.run
        api.request = request
        return api, job, artifact

    def test_result_requires_successful_recovery_job(self):
        api, job, artifact = self.fixture()
        self.assertEqual(deploy.evidence.read(api, 'result', SHA, '123', '1')['revision'], SHA)
        for state, conclusion in [('in_progress', None), ('completed', 'failure'), ('completed', 'cancelled')]:
            job.update(status=state, conclusion=conclusion)
            with self.subTest(state=state, conclusion=conclusion), self.assertRaises(deploy.trust.Refused):
                deploy.evidence.read(api, 'result', SHA, '123', '1')

    def test_stale_foreign_or_expired_evidence_refuses(self):
        for mutation in ('stale', 'expired', 'run-attempt', 'sha', 'fork'):
            api, job, artifact = self.fixture()
            if mutation == 'stale': artifact['created_at'] = '2026-11-08T09:00:00Z'
            if mutation == 'expired': artifact['expired'] = True
            if mutation == 'run-attempt': api.run['run_attempt'] = 2
            if mutation == 'sha': api.run['head_sha'] = 'f'*40
            if mutation == 'fork': api.run['head_repository'] = {'full_name': 'other/fork'}
            with self.subTest(mutation=mutation), self.assertRaises(deploy.trust.Refused):
                deploy.evidence.read(api, 'result', SHA, '123', '1')


class GpgTests(unittest.TestCase):
    def test_real_decryption_subkey_export_has_no_primary_secret(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            original, exported = root/'original', root/'exported'
            original.mkdir(mode=0o700); exported.mkdir(mode=0o700)
            def command(home, *args, data=None):
                result = subprocess.run(['gpg', '--homedir', str(home), '--batch', '--pinentry-mode', 'loopback',
                                         '--passphrase', '', *args], input=data, capture_output=True, check=True)
                return result.stdout
            try:
                command(original, '--quick-generate-key', 'Synthetic recovery #467', 'ed25519', 'cert', '1d')
                listing = command(original, '--with-colons', '--list-keys').decode()
                primary = next(x.split(':')[9] for x in listing.splitlines() if x.startswith('fpr:'))
                command(original, '--quick-add-key', primary, 'cv25519', 'encr', '1d')
                listing = command(original, '--with-colons', '--with-subkey-fingerprint', '--list-secret-keys')
                with self.assertRaises(deploy.trust.Refused): executor.key_identity(listing, 'subkey')
                subkey = [x.split(':')[9] for x in listing.decode().splitlines() if x.startswith('fpr:')][-1]
                command(exported, '--import', data=command(original, '--armor', '--export-secret-subkeys', subkey+'!'))
                observed = executor.key_identity(command(exported, '--with-colons', '--with-subkey-fingerprint', '--list-secret-keys'), 'subkey')
                self.assertEqual(observed, (primary, subkey))
                ciphertext = command(exported, '--trust-model', 'always', '--recipient', subkey+'!', '--encrypt', data=b'synthetic round trip')
                self.assertEqual(command(exported, '--decrypt', data=ciphertext), b'synthetic round trip')
            finally:
                for home in (original, exported):
                    subprocess.run(['gpgconf', '--homedir', str(home), '--kill', 'all'], capture_output=True)

    def test_cleanup_wipes_secrets_even_when_docker_refuses_cleanup(self):
        with tempfile.TemporaryDirectory() as name:
            directory = Path(name)/'recovery'; directory.mkdir()
            (directory/'gnupg').mkdir()
            (directory/'gnupg/private-key').write_text('SYNTHETIC SECRET')
            (directory/'restore').mkdir()
            (directory/'restore/restore-compose.json').write_text('{}')
            (directory/'context.json').write_text(json.dumps({'project': 'vgp-production-test-'+'a'*12}))
            with patch.object(executor, 'paths', return_value=directory), patch.dict(os.environ, {'RUNNER_TEMP': name}),                 patch.object(executor, 'invoke', side_effect=deploy.trust.Refused('cleanup failed')):
                with self.assertRaises(deploy.trust.Refused): executor.cleanup(SHA, '123', '1')
            self.assertFalse(directory.exists())

    def test_workflow_never_shares_recovery_and_deployment_credentials(self):
        workflow = (deploy.ROOT/'.github/workflows/deploy-production.yml').read_text()
        recovery, deployment = workflow.split('  recovery:', 1)[1].split('  deploy:', 1)
        self.assertIn('environment: production-recovery', recovery)
        self.assertIn('RECOVERY_GPG_KEY', recovery)
        self.assertNotIn('PRODUCTION_SSH_KEY', recovery)
        self.assertNotIn('RECOVERY_GPG_KEY', deployment)
        self.assertNotIn('RECOVERY_S3_CONFIG', deployment)
        self.assertNotIn('actions/cache', recovery)
        self.assertNotIn('self-hosted', recovery)


class RolloutTests(unittest.TestCase):
    class BackupRefused(Exception):
        pass

    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.events = []
        self.failure = None
        self.actor = MagicMock()
        self.actor.load.side_effect = lambda: self.event('load') or self.actor
        self.actor.bundle = self.root/'target-bundle'
        self.actor.plan.return_value = {'publishedPorts': [], 'prerequisites': {'noActiveWork': True, 'keycloakAdministratorAuthenticates': True},
                                       'planSha256': 'd'*64, 'target': {'version': '0.60.0', 'images': IMAGES, 'sourceRunId': '10', 'sourceRunAttempt': '1', 'securityRunId': '20'},
                                       'flyway': {'currentRank': 1, 'currentVersion': '1.0', 'targetVersion': '2.0', 'pending': ['V2_0__next.sql']}}
        self.actor.verify.return_value = {'mode': 'verified', 'targetRevision': SHA,
                                          'services': list(deploy.upgrade.PERSISTENT), 'optionalDegraded': []}
        self.cycle = MagicMock()
        self.cycle.core.Refused = self.BackupRefused
        self.cycle.config = {'admin': str(self.root), 'project': 'gameometro-production', 'state': str(self.root/'first-install/recovery'),
                             'keyring': '/public/keyring', 'recipient': 'A'*40, 'uploaderConfig': '/uploader'}
        self.cycle.journal = {'status': 'idle'}
        self.cycle.exclusive.side_effect = self.lease
        self.cycle.budget.side_effect = contextlib.nullcontext
        self.cycle.core.verify.return_value = {'backupId': BACKUP}
        self.cycle.invoke.side_effect = self.publish
        self.runtime = self.cycle.runtime_factory.return_value
        self.runtime.lock.side_effect = contextlib.nullcontext
        self.runtime.sql.return_value = b'2000|1000'
        self.runtime.backup.side_effect = lambda *_: self.event('backup')
        self.actor.stage.side_effect = lambda *_: self.event('stage')
        self.actor.apply.side_effect = lambda *_, **__: self.event('apply')
        self.actor.verify.side_effect = lambda: (self.event('verify') or {'mode': 'verified', 'targetRevision': SHA,
                                            'services': list(deploy.upgrade.PERSISTENT), 'optionalDegraded': []})
        patches = [patch.object(deploy.install, 'ADMIN', self.root), patch.object(deploy.install, 'operational_fingerprint', return_value='e'*64),
                   patch.object(deploy, 'backup_units'),
                   patch.object(deploy, 'access', side_effect=lambda _: self.event('access')),
                   patch.object(deploy.evidence, 'read', side_effect=self.read_evidence),
                   patch.object(deploy.evidence, 'job', return_value={'status': 'in_progress'}),
                   patch.object(deploy.install, 'secure'), patch.dict(os.environ, {'GH_TOKEN': 'synthetic'}), patch.object(deploy, 'load_cycle', return_value=self.cycle),
                   patch.object(deploy.upgrade, 'Upgrade', return_value=self.actor), patch.object(deploy.admin, 'STATE', self.root/'admin.json'),
                   patch.object(deploy, 'invoke', return_value=b'{"outcome":"verified"}')]
        for item in patches:
            item.start()
            self.addCleanup(item.stop)
        self.config = {'backupCycleConfig': '/existing/backup.json', 'policySha256': 'f'*64}

    def event(self, name):
        self.events.append(name)
        if name == self.failure:
            raise deploy.trust.Refused('Synthetic failure containing SECRET which must never be published')

    @contextlib.contextmanager
    def lease(self):
        self.event('cycle-lock')
        try:
            yield
        finally:
            self.event('cycle-unlock')

    def publish(self, *_):
        self.event('publish')
        path = self.root/'publish.json'
        path.write_text(json.dumps({'outcome': 'success', 'kind': 's3-publish', 'backupId': BACKUP}))
        return path

    def read_evidence(self, _, kind, *args, **kwargs):
        self.event(kind)
        if kind == 'ready': return PREFLIGHT
        record = json.loads((self.root/'deployments/123-1/deployment.json').read_text())
        return {'kind': 'isolated-restore', 'outcome': 'success', 'backupId': BACKUP, 'nonce': record['nonce'],
                'requestSha256': record['requestSha256'], 'cleanup': 'verified'}

    def rollout(self):
        return deploy.Rollout(self.config, SHA, '123', '1')

    def test_full_sequence_under_backup_lock_and_no_thaw(self):
        self.rollout().run('prepare')
        self.actor.apply.assert_not_called()
        result = self.rollout().finish()
        self.assertEqual(result['outcome'], 'verified')
        self.assertLess(self.events.index('result'), self.events.index('apply'))
        self.assertLess(self.events.index('apply'), self.events.index('verify'))
        self.assertLess(self.events.index('cycle-lock'), self.events.index('backup'))
        self.assertGreater(len(self.events) - 1, self.events.index('verify'))
        loads = [i for i, e in enumerate(self.events) if e == 'load']
        self.assertTrue(self.events.index('apply') < loads[-1] < self.events.index('verify'))
        self.runtime.thaw.assert_not_called()
        self.cycle.capture.assert_not_called()
        self.actor.apply.assert_called_once()

    def test_verification_uses_a_fresh_load_of_the_recorded_activation(self):
        # The apply actor holds the pre-upgrade ACTIVE state; verifying with it compared live
        # containers with the previous images (Deploy Production run 42595629782).
        applied, verifier = MagicMock(), MagicMock()
        applied.load.return_value, applied.bundle = applied, self.root/'target-bundle'
        applied.verify.side_effect = AssertionError('verified with the stale apply actor')
        verifier.load.side_effect = lambda: self.event('load') or verifier
        verifier.verify.return_value = {'mode': 'verified', 'targetRevision': SHA,
                                        'services': list(deploy.upgrade.PERSISTENT), 'optionalDegraded': []}
        self.rollout().run('prepare')
        actors = iter([applied, verifier])
        with patch.object(deploy.upgrade, 'Upgrade', side_effect=lambda *a, **k: next(actors)):
            self.assertEqual(self.rollout().finish()['outcome'], 'verified')
        applied.apply.assert_called_once()
        applied.verify.assert_not_called()
        verifier.verify.assert_called_once()
        verifier.apply.assert_not_called()

    def test_read_only_plan_never_stages_or_fences(self):
        self.assertEqual(self.rollout().run('plan')['outcome'], 'planned')
        self.actor.stage.assert_not_called()
        self.runtime.backup.assert_not_called()

    def test_failures_preserve_phase_and_never_retry_or_thaw(self):
        for name, phase in [('access', 'preflight'), ('ready', 'preflight'), ('stage', 'planned'),
                            ('backup', 'capturing'), ('publish', 'publishing'), ('result', 'awaiting-restore'),
                            ('apply', 'applying'), ('verify', 'verifying')]:
            with self.subTest(name=name):
                import shutil
                shutil.rmtree(self.root/'deployments', ignore_errors=True)
                self.events.clear()
                self.failure = name
                with self.assertRaises(deploy.trust.Refused):
                    self.rollout().run('prepare')
                    self.rollout().finish()
                journal = json.loads((self.root/'deployments/123-1/deployment.json').read_text())
                self.assertEqual(journal['phase'], phase)
                self.assertEqual(journal['outcome'], 'failure')
                self.assertNotIn('SECRET', json.dumps(journal))
                self.assertEqual(self.events.count(name), 1)
                self.runtime.thaw.assert_not_called()

    def test_preflight_failures_persist_only_a_specific_allowlisted_check(self):
        import shutil
        checks = [(deploy, 'access', 'access'), (deploy.evidence, 'read', 'recovery-ready'),
                  (self.actor, 'load', 'installed-runtime'), (deploy, 'load_cycle', 'backup-cycle'),
                  (self.cycle, 'exclusive', 'backup-lock'), (self.cycle, 'preflight', 'backup-runtime'),
                  (self.cycle, 'admission', 'host-s3-admission'), (deploy, 'backup_units', 'backup-services'),
                  (self.actor, 'plan', 'upgrade-plan')]
        for target, method, check in checks:
            with self.subTest(check=check):
                shutil.rmtree(self.root/'deployments', ignore_errors=True)
                with patch.object(target, method, side_effect=deploy.trust.Refused('SECRET child payload')):
                    with self.assertRaises(deploy.trust.Refused):
                        self.rollout().run('plan')
                journal = (self.root/'deployments/123-1/deployment.json').read_text()
                self.assertEqual(json.loads(journal)['check'], check)
                self.assertNotIn('SECRET', journal)
                self.runtime.backup.assert_not_called()
                self.actor.apply.assert_not_called()

    def test_host_failure_reports_stage_and_category_without_exception_or_token(self):
        token = self.root/'read-token'
        token.write_text('SECRET protected token')
        self.config['githubTokenFile'] = str(token)
        self.actor.load.side_effect = FileNotFoundError('SECRET /private/source/path')
        output = io.StringIO()
        with patch('sys.argv', ['production_deploy.py', '--host', 'plan', SHA, '123', '1']), \
                patch.object(os, 'geteuid', return_value=0), patch.object(deploy, 'read_config', return_value=self.config), \
                patch.object(deploy, 'admission'), patch.object(deploy.upgrade.control, 'signal_handlers'), \
                patch.object(deploy.upgrade.control, 'watch_session'), contextlib.redirect_stdout(output):
            self.assertEqual(deploy.main(), 1)
        receipt = json.loads(output.getvalue())
        self.assertEqual(receipt['check'], 'installed-runtime')
        self.assertEqual(receipt['category'], 'missing-file')
        self.assertNotIn('SECRET', output.getvalue())
        self.assertNotIn('/private/', output.getvalue())
        self.runtime.backup.assert_not_called()
        self.actor.apply.assert_not_called()

    def test_capture_refusals_distinguish_lease_and_recheck_without_fencing(self):
        import shutil
        cases = [
            (self.runtime, 'lock', 'Another recovery/backup actor is active.', 'capture-lease', 'recovery-lock-busy'),
            (self.cycle, 'preflight', 'A synchronization is running; the capture is deferred.',
             'capture-preflight', 'active-synchronization'),
            (self.cycle, 'preflight', 'SECRET raw child failure', 'capture-preflight', 'check-refused'),
        ]
        for owner, operation, message, stage, category in cases:
            with self.subTest(stage=stage, category=category):
                shutil.rmtree(self.root/'deployments', ignore_errors=True)
                rollout = self.rollout()
                failure = self.BackupRefused(message)
                effect = [None, failure] if operation == 'preflight' else failure
                with patch.object(owner, operation, side_effect=effect), self.assertRaises(self.BackupRefused):
                    rollout.run('prepare')
                self.assertEqual(rollout.record['check'], stage)
                self.assertEqual(rollout.record['category'], category)
                self.assertNotIn('SECRET', json.dumps(rollout.record))
                self.runtime.backup.assert_not_called()
                self.runtime.thaw.assert_not_called()

    def test_same_dispatch_cannot_be_replayed(self):
        self.rollout().run('plan')
        with self.assertRaises(deploy.trust.Refused): self.rollout().run('prepare')
        self.runtime.backup.assert_not_called()

    def test_scheduled_backup_pending_refuses_before_capture(self):
        self.cycle.journal['status'] = 'upload-pending'
        with self.assertRaises(deploy.trust.Refused): self.rollout().run('prepare')
        self.runtime.backup.assert_not_called()

    def test_foreign_restore_or_missing_cleanup_blocks_apply(self):
        self.rollout().run('prepare')
        valid = self.read_evidence(None, 'result')
        for key, value in (('backupId', 'd'*32), ('cleanup', 'unknown'), ('nonce', '0'*64), ('requestSha256', '0'*64)):
            with self.subTest(key=key), patch.object(deploy.evidence, 'read', return_value={**valid, key: value}):
                with self.assertRaises(deploy.trust.Refused): self.rollout().finish()
        self.actor.apply.assert_not_called()

    def test_failed_publication_blocks_restoration(self):
        def failed(*_):
            path = self.root/'publish.json'
            path.write_text(json.dumps({'outcome': 'failure', 'kind': 's3-publish', 'backupId': BACKUP}))
            return path
        self.cycle.invoke.side_effect = failed
        with self.assertRaises(deploy.trust.Refused): self.rollout().run('prepare')
        self.assertNotIn('result', self.events)
        self.actor.apply.assert_not_called()

    def test_session_eof_before_capture_blocks_backup(self):
        self.actor.stage.side_effect = lambda *_: deploy.upgrade.control.CANCEL.set()
        try:
            with self.assertRaises(deploy.trust.Refused): self.rollout().run('prepare')
            self.runtime.backup.assert_not_called()
        finally:
            deploy.upgrade.control.CANCEL.clear()

    # --- ADR-0043: the restored pair is online; the fence is the final pair's alone, or none ---
    def online(self, activation='fenced', mode='online'):
        self.cycle.capture_mode.return_value = mode
        self.runtime.snapshot.side_effect = lambda *_: self.event('snapshot')
        self.actor.plan.return_value = {**self.actor.plan.return_value, 'activation': activation}
        self.actor.handover.side_effect = lambda *_, **__: self.event('handover')

    def test_restore_runs_on_an_online_pair_and_only_the_final_pair_is_fenced(self):
        self.online()
        self.rollout().run('prepare')
        self.assertIn('snapshot', self.events)
        self.runtime.backup.assert_not_called()
        self.assertEqual(self.rollout().finish()['outcome'], 'verified')
        order = [e for e in self.events if e in ('snapshot', 'publish', 'result', 'backup', 'apply', 'verify')]
        self.assertEqual(order, ['snapshot', 'publish', 'result', 'backup', 'publish', 'apply', 'verify'])
        kwargs = self.actor.apply.call_args.kwargs
        self.assertEqual((kwargs['backup'].name, kwargs['proof'].name, kwargs['offhost'].name), ('final-pair', 'pair', 'final-publish.json'))
        journal = json.loads((self.root/'deployments/123-1/deployment.json').read_text())
        self.assertEqual((journal['restoredCapture'], journal['activation'], journal['finalBackupId']), ('online', 'fenced', BACKUP))
        self.runtime.thaw.assert_not_called()

    def test_a_compatible_release_hands_over_without_any_fence(self):
        self.online('handover')
        self.rollout().run('prepare')
        self.assertEqual(self.rollout().finish()['outcome'], 'verified')
        self.actor.handover.assert_called_once_with('d'*64, reference='Actions:123:attempt:1')
        self.actor.apply.assert_not_called()
        self.runtime.backup.assert_not_called()
        self.assertLess(self.events.index('result'), self.events.index('handover'))

    def test_the_record_names_the_dependencies_the_plan_keeps(self):
        self.actor.plan.return_value = {**self.actor.plan.return_value, 'dependencies': {
            'keycloak': {'kept': True}, 'caddy': {'kept': False}, 'catalogue-localizer': {'kept': True}}}
        self.rollout().run('prepare')
        journal = json.loads((self.root/'deployments/123-1/deployment.json').read_text())
        self.assertEqual(journal['keptDependencies'], ['catalogue-localizer', 'keycloak'])

    def test_without_memory_for_the_copy_the_restored_pair_is_the_fenced_one(self):
        self.online('handover', mode='fenced-fallback')
        self.rollout().run('prepare')
        self.runtime.snapshot.assert_not_called()
        self.rollout().finish()
        self.assertEqual(self.events.count('backup'), 1)
        self.assertNotIn('proof', self.actor.apply.call_args.kwargs)
        self.actor.handover.assert_not_called()

    def test_a_failed_final_capture_never_applies(self):
        self.online()
        self.rollout().run('prepare')
        self.failure = 'backup'
        with self.assertRaises(deploy.trust.Refused):
            self.rollout().finish()
        journal = json.loads((self.root/'deployments/123-1/deployment.json').read_text())
        self.assertEqual((journal['phase'], journal['check']), ('final-capturing', 'final-capture-pair'))
        self.actor.apply.assert_not_called()
        self.runtime.thaw.assert_not_called()

    def test_interrupt_does_not_adopt_or_reopen_fence(self):
        self.runtime.backup.side_effect = KeyboardInterrupt
        with self.assertRaises(KeyboardInterrupt): self.rollout().run('prepare')
        self.runtime.thaw.assert_not_called()
        self.actor.apply.assert_not_called()
        self.assertEqual(json.loads((self.root/'deployments/123-1/deployment.json').read_text())['phase'], 'capturing')


class BackupUnitTests(unittest.TestCase):
    def test_only_existing_execstart_paths_change(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            target = Path('/srv/gameometro/installations/' + 'b'*12 + '-private/candidate')
            configuration = Path('/etc/gameometro/production/backup-cycle.json')
            original = {}
            for unit, command in (('gameometro-backup.service', 'run'), ('gameometro-backup-reconcile.service', 'reconcile')):
                text = ('[Service]\nExecStart=/usr/bin/python3 /srv/gameometro/installations/' + 'a'*12
                        + '-private/candidate/deploy/public-production/bin/backup-cycle ' + command
                        + ' --config ' + str(configuration) + '\nProtectSystem=strict\nReadWritePaths=/existing\n')
                (root/unit).write_text(text)
                original[unit] = text
            timer = root/'gameometro-backup.timer'
            timer.write_text('NEVER CHANGE')
            def systemctl(args, **_):
                if 'FragmentPath' in ' '.join(str(a) for a in args): return str(root/args[2]).encode()
                return b''
            with patch.object(deploy, 'BACKUP_UNITS', root), patch.object(deploy.install, 'secure'), patch.object(deploy, 'invoke', side_effect=systemctl):
                deploy.backup_units(configuration, target)
                self.assertEqual((root/'gameometro-backup.service').read_text(), original['gameometro-backup.service'])
                deploy.backup_units(configuration, target, apply=True)
                for unit in original:
                    self.assertEqual((root/unit).read_text(), original[unit].replace('a'*12, 'b'*12))
                self.assertEqual(timer.read_text(), 'NEVER CHANGE')
                # Different command or extra ExecStart refuses before changing either unit.
                path = root/'gameometro-backup-reconcile.service'
                path.write_text(path.read_text() + 'ExecStart=/bin/sh -c evil\n')
                with self.assertRaises(deploy.trust.Refused): deploy.backup_units(configuration, target, apply=True)

    def test_installed_cleanup_unit_is_retargeted_with_the_backup_units(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            target = Path('/srv/gameometro/installations/' + 'b'*12 + '-private/candidate')
            configuration = Path('/etc/gameometro/production/backup-cycle.json')
            for unit, command in (('gameometro-backup.service', 'run'), ('gameometro-backup-reconcile.service', 'reconcile')):
                (root/unit).write_text('[Service]\nExecStart=/usr/bin/python3 /opt/gameometro/runtime/deploy/public-production/bin/backup-cycle '
                                       + command + ' --config ' + str(configuration) + '\n')
            cleanup = root/deploy.CLEANUP_UNIT
            source = ('[Service]\nExecStart=/usr/bin/python3 /opt/gameometro/runtime/deploy/public-production/bin/unverified-cleanup run'
                      ' --config /etc/gameometro/production/unverified-cleanup.json\nReadWritePaths=/var/lib/gameometro/production\n')
            cleanup.write_text(source)
            timer = root/'gameometro-unverified-cleanup.timer'
            timer.write_text('NEVER CHANGE')
            drops = {}
            def systemctl(args, **_):
                if 'FragmentPath' in ' '.join(map(str, args)): return str(root/args[2]).encode()
                if 'DropInPaths' in ' '.join(map(str, args)): return drops.get(args[2], b'')
                return b''
            with patch.object(deploy, 'BACKUP_UNITS', root), patch.object(deploy.install, 'secure'), patch.object(deploy, 'invoke', side_effect=systemctl):
                deploy.backup_units(configuration, target, apply=True)
                self.assertEqual(cleanup.read_text(), source.replace('/opt/gameometro/runtime', str(target)))
                self.assertEqual(timer.read_text(), 'NEVER CHANGE')
                # The backup keyring override is not an accepted cleanup override.
                drops[deploy.CLEANUP_UNIT] = str(root/(deploy.CLEANUP_UNIT + '.d')/'keyring.conf').encode()
                with self.assertRaises(deploy.trust.Refused): deploy.backup_units(configuration, target, apply=True)
                drops.clear()
                # Another tool or configuration under the cleanup unit refuses before any unit changes.
                cleanup.write_text(source.replace('unverified-cleanup run', 'backup-cycle run'))
                backup = (root/'gameometro-backup.service').read_text()
                with self.assertRaises(deploy.trust.Refused): deploy.backup_units(configuration, target, apply=True)
                self.assertEqual((root/'gameometro-backup.service').read_text(), backup)

    def test_installed_deletion_runner_is_retargeted_and_restarted_onto_the_release(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            target = Path('/srv/gameometro/installations/' + 'b'*12 + '-private/candidate')
            configuration = Path('/etc/gameometro/production/backup-cycle.json')
            for unit, command in (('gameometro-backup.service', 'run'), ('gameometro-backup-reconcile.service', 'reconcile')):
                (root/unit).write_text('[Service]\nExecStart=/usr/bin/python3 /opt/gameometro/runtime/deploy/public-production/bin/backup-cycle '
                                       + command + ' --config ' + str(configuration) + '\n')
            template = (deploy.ROOT/'deploy/public-production/systemd'/deploy.DELETION_UNIT).read_text()
            runner = root/deploy.DELETION_UNIT
            runner.write_text(template)
            calls, drops = [], {}
            def systemctl(args, **_):
                calls.append([str(a) for a in args])
                if 'FragmentPath' in ' '.join(map(str, args)): return str(root/args[2]).encode()
                if 'DropInPaths' in ' '.join(map(str, args)): return drops.get(args[2], b'')
                return b''
            restart = ['/usr/bin/systemctl', 'try-restart', '--no-block', deploy.DELETION_UNIT]
            with patch.object(deploy, 'BACKUP_UNITS', root), patch.object(deploy.install, 'secure'), patch.object(deploy, 'invoke', side_effect=systemctl):
                deploy.backup_units(configuration, target, apply=True)
                self.assertEqual(runner.read_text(), template.replace('/opt/gameometro/runtime', str(target)))
                self.assertIn(restart, calls)
                # An unchanged unit is not restarted.
                calls.clear()
                deploy.backup_units(configuration, target, apply=True)
                self.assertNotIn(restart, calls)
                for changed in (runner.read_text().replace('account-deletion.json', 'other.json'),
                                runner.read_text().replace('account-deletion run', 'unverified-cleanup run')):
                    runner.write_text(changed)
                    with self.assertRaises(deploy.trust.Refused): deploy.backup_units(configuration, target, apply=True)
                runner.write_text(template)
                drops[deploy.DELETION_UNIT] = str(root/(deploy.DELETION_UNIT + '.d')/'keyring.conf').encode()
                with self.assertRaises(deploy.trust.Refused): deploy.backup_units(configuration, target, apply=True)

    def test_installed_telemetry_unit_is_retargeted_and_held_to_its_template(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            target = Path('/srv/gameometro/installations/' + 'b'*12 + '-private/candidate')
            configuration = Path('/etc/gameometro/production/backup-cycle.json')
            for unit, command in (('gameometro-backup.service', 'run'), ('gameometro-backup-reconcile.service', 'reconcile')):
                (root/unit).write_text('[Service]\nExecStart=/usr/bin/python3 /opt/gameometro/runtime/deploy/public-production/bin/backup-cycle '
                                       + command + ' --config ' + str(configuration) + '\n')
            # The owner installs the shipped template unchanged; the release repoints it.
            template = (deploy.ROOT/'deploy/public-production/observability/systemd'/deploy.TELEMETRY_UNIT).read_text()
            telemetry = root/deploy.TELEMETRY_UNIT
            telemetry.write_text(template)
            timer = root/'gameometro-telemetry.timer'
            timer.write_text('NEVER CHANGE')
            drops = {}
            def systemctl(args, **_):
                if 'FragmentPath' in ' '.join(map(str, args)): return str(root/args[2]).encode()
                if 'DropInPaths' in ' '.join(map(str, args)): return drops.get(args[2], b'')
                return b''
            with patch.object(deploy, 'BACKUP_UNITS', root), patch.object(deploy.install, 'secure'), patch.object(deploy, 'invoke', side_effect=systemctl):
                deploy.backup_units(configuration, target, apply=True)
                self.assertEqual(telemetry.read_text(), template.replace('/opt/gameometro/runtime', str(target)))
                self.assertEqual(timer.read_text(), 'NEVER CHANGE')
                # A second release repoints the already repointed unit.
                deploy.backup_units(configuration, Path(str(target).replace('b'*12, 'c'*12)), apply=True)
                self.assertIn('c'*12 + '-private/candidate/deploy/public-production/observability/sample-host.py', telemetry.read_text())
                repointed = telemetry.read_text()
                # Any drop-in, or a changed evidence path or argument, refuses before any unit changes.
                drops[deploy.TELEMETRY_UNIT] = str(root/(deploy.TELEMETRY_UNIT + '.d')/'keyring.conf').encode()
                with self.assertRaises(deploy.trust.Refused): deploy.backup_units(configuration, target, apply=True)
                drops.clear()
                backup = (root/'gameometro-backup.service').read_text()
                for changed in (repointed.replace('offhost.json', 'other.json'),
                                repointed.replace(' --cleanup-receipt', ' --project other --cleanup-receipt'),
                                repointed.replace('sample-host.py', 'verify-offhost.py')):
                    telemetry.write_text(changed)
                    with self.assertRaises(deploy.trust.Refused): deploy.backup_units(configuration, target, apply=True)
                    self.assertEqual((root/'gameometro-backup.service').read_text(), backup)

    def test_accepted_keyring_override_is_preserved_and_other_directives_refuse(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            target = Path('/srv/gameometro/installations/' + 'b'*12 + '-private/candidate')
            config = Path('/etc/gameometro/production/backup-cycle.json')
            original = {}
            overrides = {}
            for unit, command in (('gameometro-backup.service', 'run'), ('gameometro-backup-reconcile.service', 'reconcile')):
                source = '[Service]\nExecStart=/usr/bin/python3 /srv/gameometro/installations/'+'a'*12+'-private/candidate/deploy/public-production/bin/backup-cycle '+command+' --config '+str(config)+'\n'
                (root/unit).write_text(source)
                original[unit] = source
                dropin = root/(unit+'.d')/'keyring.conf'
                dropin.parent.mkdir()
                dropin.write_text('[Service]\n# Approved #471 gpg-agent socket path.\nReadWritePaths=/etc/gameometro/production/backup-public-keyring\n')
                overrides[unit] = dropin
            def systemctl(args, **_):
                if 'FragmentPath' in ' '.join(map(str,args)): return str(root/args[2]).encode()
                if 'DropInPaths' in ' '.join(map(str,args)): return str(overrides[args[2]]).encode()
                return b''
            with patch.object(deploy,'BACKUP_UNITS',root), patch.object(deploy.install,'secure'), patch.object(deploy,'invoke',side_effect=systemctl):
                before = {unit:path.read_bytes() for unit,path in overrides.items()}
                deploy.backup_units(config,target,apply=True)
                for unit,path in overrides.items():
                    self.assertEqual(path.read_bytes(),before[unit])
                    self.assertEqual((root/unit).read_text(),original[unit].replace('a'*12,'b'*12))
                modified = overrides['gameometro-backup-reconcile.service']
                modified.write_text(modified.read_text()+'ExecStart=/bin/sh -c unwanted\n')
                with self.assertRaises(deploy.trust.Refused): deploy.backup_units(config,target,apply=True)



class TransportTests(unittest.TestCase):
    def test_ssh_stdin_remains_open_until_remote_finishes(self):
        with tempfile.TemporaryDirectory() as name, patch.dict(os.environ, {'RUNNER_TEMP': name, 'DEPLOY_HOST': 'gameometro-prod.example.ts.net'}):
            (Path(name)/'production-ssh').mkdir()
            # Actual subprocess verifies EOF is not sent; no SSH or network.
            real = subprocess.Popen
            def substitute(*_, **kw):
                return real(['python3', '-c', 'import select,sys;sys.exit(1 if select.select([sys.stdin],[],[],0.1)[0] else 0)'], **kw)
            with patch.object(deploy.subprocess, 'Popen', side_effect=substitute):
                self.assertEqual(deploy.connect(SHA, '123', '1', 'prepare'), 0)

    def test_timeout_terminates_transport_without_retry(self):
        with tempfile.TemporaryDirectory() as name, patch.dict(os.environ, {'RUNNER_TEMP': name, 'DEPLOY_HOST': 'gameometro-prod.example.ts.net'}):
            (Path(name)/'production-ssh').mkdir()
            process = MagicMock()
            process.wait.side_effect = [subprocess.TimeoutExpired('ssh', 10000), 0]
            process.poll.return_value = None
            with patch.object(deploy.subprocess, 'Popen', return_value=process) as spawn:
                with self.assertRaises(subprocess.TimeoutExpired): deploy.connect(SHA, '123', '1', 'prepare')
            self.assertEqual(spawn.call_count, 1)
            process.terminate.assert_called_once()
            process.stdin.close.assert_called_once()

    def test_ssh_failures_use_a_fixed_vocabulary(self):
        cases = {
            b'ssh: Could not resolve hostname gameometro-prod.example.ts.net: Name or service not known': 'name-resolution',
            b'ssh: connect to host gameometro-prod.example.ts.net port 22: Connection refused': 'connection-refused',
            b'ssh: connect to host gameometro-prod.example.ts.net port 22: Connection timed out': 'connection-timeout',
            b'ssh: connect to host 100.69.1.2 port 22: No route to host': 'unreachable',
            b'Host key verification failed.': 'host-key',
            b'vgp-production-deploy@100.69.1.2: Permission denied (publickey).': 'authentication',
            b'kex_exchange_identification: read: Connection reset by peer': 'closed-before-authentication',
            b'something new from 100.69.1.2': 'transport-other',
        }
        for stderr, expected in cases.items():
            self.assertEqual(deploy.ssh_failure(255, stderr), expected)
        self.assertEqual(deploy.ssh_failure(1, b''), 'remote-exit')
        self.assertEqual(deploy.ssh_failure(1, b'sudo: a password is required'), 'remote-sudo')

    def test_transport_diagnosis_never_echoes_ssh_output_or_addresses(self):
        host = 'gameometro-prod.example.ts.net'
        stderr = b'ssh: connect to host ' + host.encode() + b' (100.69.1.2) port 22: Connection timed out'
        with patch.object(deploy.socket, 'getaddrinfo', return_value=[(0, 0, 0, '', ('100.69.1.2', 22))]), \
                patch.object(deploy.subprocess, 'run', return_value=subprocess.CompletedProcess([], 0, b'pong from gameometro-prod (100.69.1.2) via DERP(fra) in 31ms', b'')):
            diagnosis = deploy.transport_diagnosis(255, host, stderr)
        self.assertEqual(diagnosis, {'sshExit': 255, 'sshFailure': 'connection-timeout', 'resolution': 'tailnet', 'tailnetPing': 'relayed'})
        rendered = json.dumps(diagnosis)
        for private in (host, '100.69.1.2', 'fra', 'gameometro-prod'):
            self.assertNotIn(private, rendered)
        # A remote refusal reached the host: no network probe is needed or run.
        with patch.object(deploy.subprocess, 'run') as probe:
            self.assertEqual(deploy.transport_diagnosis(1, host, b''), {'sshExit': 1, 'sshFailure': 'remote-exit'})
        probe.assert_not_called()

    def test_reachability_probes_report_only_categories(self):
        with patch.object(deploy.socket, 'getaddrinfo', side_effect=socket.gaierror):
            self.assertEqual(deploy.resolution('h'), 'unresolved')
        with patch.object(deploy.socket, 'getaddrinfo', return_value=[(0, 0, 0, '', ('203.0.113.7', 22))]):
            self.assertEqual(deploy.resolution('h'), 'outside-tailnet')
        with patch.object(deploy.subprocess, 'run', return_value=subprocess.CompletedProcess([], 0, b'pong from p (100.69.1.2) via 203.0.113.7:41641 in 4ms', b'')):
            self.assertEqual(deploy.tailnet_ping('h'), 'direct')
        with patch.object(deploy.subprocess, 'run', return_value=subprocess.CompletedProcess([], 1, b'', b'no reply')):
            self.assertEqual(deploy.tailnet_ping('h'), 'no-reply')
        with patch.object(deploy.subprocess, 'run', side_effect=FileNotFoundError):
            self.assertEqual(deploy.tailnet_ping('h'), 'unavailable')

    def test_runner_prints_the_transport_diagnosis_before_refusing(self):
        with tempfile.TemporaryDirectory() as name, patch.dict(os.environ, {'RUNNER_TEMP': name, 'DEPLOY_HOST': 'gameometro-prod.example.ts.net', 'GH_TOKEN': 't'}):
            (Path(name)/'production-ssh').mkdir()
            (Path(name)/'production-ssh'/'ssh-stderr').write_bytes(b'ssh: Could not resolve hostname gameometro-prod.example.ts.net')
            with patch.object(deploy, 'admission'), patch.object(deploy.evidence, 'read'), \
                    patch.object(deploy, 'connect', return_value=255), \
                    patch.object(deploy, 'resolution', return_value='unresolved'), \
                    patch.object(deploy, 'tailnet_ping', return_value='direct'), \
                    patch('builtins.print') as printed:
                with self.assertRaises(deploy.trust.Refused): deploy.runner('prepare', SHA, '123', '1')
            self.assertEqual(json.loads(printed.call_args.args[0]), {'hostTransport': {
                'sshExit': 255, 'sshFailure': 'name-resolution', 'resolution': 'unresolved', 'tailnetPing': 'direct'}})


class ReceiptTests(unittest.TestCase):
    def test_verified_receipt_requires_every_proof_and_exact_runner_identity(self):
        previous = Path.cwd()
        with tempfile.TemporaryDirectory() as name:
            os.chdir(name)
            try:
                value = {'revision': SHA, 'runId': '123', 'attempt': '1', 'outcome': 'verified', 'phase': 'complete',
                         'mode': 'verified', 'admin': 'verified', 'backup': 'published-and-restored',
                         'backupServices': 'reconciled', 'backupId': BACKUP,
                         'planSha256': 'd'*64, 'adapterFingerprint': 'e'*64, 'version': '0.60.0', 'images': IMAGES,
                         'sourceRunId': '10', 'sourceRunAttempt': '1', 'securityRunId': '20',
                         'services': list(deploy.upgrade.PERSISTENT),
                         'migrations': {'currentRank': 1, 'currentVersion': '1.0', 'targetVersion': '2.0', 'pending': ['V2_0__next.sql']}}
                Path('release.json').write_text(json.dumps({'source_revision': SHA, 'images': IMAGES, 'adapterFingerprint': 'e'*64, 'source_run_id': '10', 'source_run_attempt': '1', 'securityRunId': '20'}))
                Path('raw').write_text(json.dumps(value))
                with patch('builtins.print'):
                    self.assertEqual(deploy.summarize(Path('raw'), SHA, '123', '1', 'false'), 0)
                    for key in ('revision', 'mode', 'admin', 'backupServices', 'backupId', 'images', 'migrations'):
                        invalid = copy.deepcopy(value)
                        invalid.pop(key)
                        Path('raw').write_text(json.dumps(invalid))
                        self.assertEqual(deploy.summarize(Path('raw'), SHA, '123', '1', 'false'), 1, key)
                    Path('raw').write_text(json.dumps({**value, 'keptDependencies': ['keycloak']}))
                    self.assertEqual(deploy.summarize(Path('raw'), SHA, '123', '1', 'false'), 0)
                    self.assertEqual(json.loads(Path('deployment-receipt.json').read_text())['keptDependencies'], ['keycloak'])
                    Path('raw').write_text(json.dumps({**value, 'keptDependencies': ['postgres']}))
                    self.assertEqual(deploy.summarize(Path('raw'), SHA, '123', '1', 'false'), 1)
                    Path('raw').write_text(json.dumps(value))
                    Path('release.json').write_text(json.dumps({'source_revision': SHA, 'images': IMAGES, 'adapterFingerprint': 'f'*64}))
                    self.assertEqual(deploy.summarize(Path('raw'), SHA, '123', '1', 'false'), 1)
            finally:
                os.chdir(previous)

    def test_failed_recovery_handoff_keeps_awaiting_phase_in_summary(self):
        previous = Path.cwd()
        with tempfile.TemporaryDirectory() as name:
            os.chdir(name)
            try:
                Path('raw').write_text(json.dumps({'kind': 'recovery-request', 'revision': SHA, 'runId': '123', 'attempt': '1'}))
                with patch('builtins.print'):
                    self.assertEqual(deploy.summarize(Path('raw'), SHA, '123', '1', 'false'), 1)
                self.assertEqual(json.loads(Path('deployment-receipt.json').read_text())['phase'], 'awaiting-restore')
            finally:
                os.chdir(previous)

    def test_failed_deployment_summary_retains_only_allowlisted_context(self):
        previous = Path.cwd()
        with tempfile.TemporaryDirectory() as name:
            os.chdir(name)
            try:
                base = {'revision': SHA, 'runId': '123', 'attempt': '1', 'outcome': 'failure', 'phase': 'preflight'}
                for check, category, expected in [('upgrade-plan', 'check-refused', True),
                                                   ('capture-lease', 'recovery-lock-busy', True),
                                                   ('SECRET child output', 'SECRET error', False),
                                                   ({'SECRET': 'value'}, ['SECRET'], False)]:
                    Path('raw').write_text(json.dumps({**base, 'check': check, 'category': category, 'reason': 'SECRET'}))
                    output = io.StringIO()
                    with contextlib.redirect_stdout(output):
                        self.assertEqual(deploy.summarize(Path('raw'), SHA, '123', '1', 'true'), 1)
                    receipt = Path('deployment-receipt.json').read_text()
                    self.assertNotIn('SECRET', receipt + output.getvalue())
                    details = json.loads(receipt)
                    self.assertEqual('check' in details, expected)
                    self.assertEqual('category' in details, expected)
                    if expected:
                        self.assertIn(category, output.getvalue())
                Path('raw').write_text(json.dumps({**base, 'runId': '456', 'check': 'upgrade-plan'}))
                with patch('builtins.print'):
                    deploy.summarize(Path('raw'), SHA, '123', '1', 'true')
                self.assertNotIn('check', json.loads(Path('deployment-receipt.json').read_text()))
            finally:
                os.chdir(previous)

    def test_exception_categories_never_include_raw_exception_text(self):
        for error, expected in [(FileNotFoundError('SECRET /private/path'), 'missing-file'),
                                (PermissionError('SECRET'), 'permission-denied'),
                                (subprocess.TimeoutExpired('SECRET', 10), 'timeout'),
                                (KeyboardInterrupt('SECRET'), 'interrupted'),
                                (deploy.trust.Refused('SECRET child output'), 'check-refused'),
                                (RuntimeError('SECRET'), 'unexpected')]:
            self.assertEqual(deploy.failure_category(error), expected)

    def test_raw_errors_and_secrets_never_enter_artifact(self):
        previous = Path.cwd()
        with tempfile.TemporaryDirectory() as name:
            os.chdir(name)
            try:
                Path('raw').write_text('{"SECRET":"value","outcome":"verified"}')
                self.assertEqual(deploy.summarize(Path('raw'), SHA, '123', '1', 'false'), 1)
                self.assertNotIn('SECRET', Path('deployment-receipt.json').read_text())
                Path('raw').write_text('SECRET: invalid JSON')
                self.assertEqual(deploy.summarize(Path('raw'), SHA, '123', '1', 'false'), 1)
                self.assertNotIn('SECRET', Path('deployment-receipt.json').read_text())
            finally: os.chdir(previous)



if __name__ == '__main__':
    unittest.main()
