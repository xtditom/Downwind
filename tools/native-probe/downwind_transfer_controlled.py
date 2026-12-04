"""Phase 1.2D.2 endpoint approval and reference artifact."""

import hashlib
import json
from time import monotonic

from downwind_https import open_https
from downwind_transfer import TransferError, stage


APPROVED_HOST = "developer.mozilla.org"
APPROVED_PATH = "/shared-assets/videos/flower.mp4"
APPROVED_URL = f"https://{APPROVED_HOST}{APPROVED_PATH}"
EXPECTED_BYTES = 1128375
EXPECTED_SHA256 = "0cd83d944a6ca7822b4a8306cecc60a36e859b041f6702c6a1ad9ead78924451"


def authorize(url):
    if url != APPROVED_URL:
        raise TransferError("POLICY_DENIED")


def run_controlled(native_dir, filename, url, limit, poll_job):
    evidence = {"requests": 0}

    def open_response(request_url, checkpoint):
        body, length = open_https(request_url, limit, authorize, checkpoint, evidence)
        if length != EXPECTED_BYTES:
            body.close()
            raise TransferError("ARTIFACT_MISMATCH")
        return body, length

    def verify(target, checkpoint):
        started = monotonic()
        digest = hashlib.sha256()
        with target.open("rb") as file:
            while chunk := file.read(65536):
                checkpoint()
                digest.update(chunk)
        evidence.update(hash_ms=round((monotonic() - started) * 1000), sha256=digest.hexdigest())
        if digest.hexdigest() != EXPECTED_SHA256:
            raise TransferError("ARTIFACT_MISMATCH")

    try:
        if limit != EXPECTED_BYTES:
            raise TransferError("POLICY_DENIED")
        report = stage(native_dir, filename, url, limit, open_response, poll_job, verify=verify, evidence=evidence)
    except TransferError as error:
        report = {"failure": error.args[0]}
    except OSError:
        report = {"failure": "STORAGE"}
    except Exception:
        report = {"failure": "ENGINE"}
    return json.dumps({**report, "evidence": evidence})
