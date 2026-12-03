# Kegongfang evaluation snapshot

- This repository is a fixed pre-integration evaluation snapshot. Read README.md, LICENSE, docs/LICENSE-SCOPE.md and docs/SUBMISSION-SNAPSHOT.md before changes.
- Do not import newer integration branches, partner modules, runtime files, credentials or production data into this snapshot without explicit approval.
- Preserve upstream copyright, both original MIT license files and applicable third-party notices. Evaluation-only terms cover only original contributions within the publisher's actual authority; they do not revoke prior grants.
- Keep this repository private unless the owner explicitly approves a visibility change. Do not add collaborators, deploy or invoke paid providers as part of a source update.
- Keep source baseline identity and delivery deltas reviewable. Run release boundaries, configuration boundaries and appropriate checks before a local commit; push only within the owner's authorization.
- Baseline verification uses `python3 scripts/release_boundary.py --history`, `bash backend/script/security/config-boundary.sh` and the existing test workflow. No code or deployment change is implied by a documentation/licensing update.
