# Documentation map

## Current documents

These describe the project as it is. Update them as milestones change the facts.

| Document | Holds |
| --- | --- |
| [STATUS](STATUS.md) | Current checkpoint, approved scope, next step |
| [BACKLOG](BACKLOG.md) | The authoritative register of open blockers, defects, verification gaps, improvements, technical debt and owner decisions, with IDs, priorities and target milestones |
| [BUILD_INPUTS](BUILD_INPUTS.md) | Build inputs that are not in Git: inventory, digests, tiers, local archives, restore and verification, restricted material |
| [REQUIREMENTS](REQUIREMENTS.md) | Product vision, requirements, design intentions, scope limits |
| [ARCHITECTURE](ARCHITECTURE.md) | Decisions and their reasons, components, boundaries |
| [DESIGN_SYSTEM](DESIGN_SYSTEM.md) | Profiles, navigation and screen behaviour; what is approved, provisional, deferred and undecided |
| [ROADMAP](ROADMAP.md) | Milestones, their state and acceptance criteria |
| [TESTING](TESTING.md) | Build, test and device procedures |
| [RELEASE_ENGINE](RELEASE_ENGINE.md) | Release build, open blockers and owner decisions, component pins, versioning |
| [RELEASE_SIGNING](RELEASE_SIGNING.md) | Release key scheme, custody and the signing script procedure |
| [releases](releases/26.0c.12-alpha.1.md) | The text of each GitHub release, one file per version |
| [AGENTS](../AGENTS.md) | Working rules and what needs owner approval |

## Subsystem references

Describe code in use. Dated measurements inside them belong to the phase named.

[Download capabilities](DOWNLOAD_CAPABILITIES.md) · [Engine updates and player admission](ENGINE_UPDATES.md) · [JavaScript sandbox](JAVASCRIPT_SANDBOX.md) · [Native engine builds](NATIVE_BUILD.md) · [Media postprocessing](MEDIA_POSTPROCESSING.md) · [Publication to Downloads](MEDIA_PUBLICATION.md) · [Multi-stream coordination](MULTISTREAM_DOWNLOAD.md) · [Reference-player capture and review](REFERENCE_EXTRACTION.md)

## Evidence records

Historical. Each records one phase as it stood; plans, limits and proposals in them may be superseded. Do not edit their results.

- **History:** [checkpoints and timeline](STATUS_HISTORY.md), [live YouTube runs](LIVE_YOUTUBE_COMPATIBILITY.md)
- **Engines:** [research](ENGINE_RESEARCH.md), [engine probe](ENGINE_PROBE.md), [Python](PYTHON_PROBE.md), [FFmpeg](FFMPEG_PROBE.md), [OpenSSL](OPENSSL_PROBE.md), [QuickJS](QUICKJS_PROBE.md)
- **Transfer:** [staging](CORE_TRANSFER_FOUNDATION.md), [HTTPS](CORE_HTTPS_TRANSFER.md), [end to end](END_TO_END_DOWNLOAD.md)
- **Extraction:** [metadata preflight](LIVE_METADATA_PREFLIGHT.md), [format probe](LIVE_FORMAT_PROBE.md), [zero-format diagnosis](FORMAT_DIAGNOSIS.md), [extractor compatibility](EXTRACTOR_COMPATIBILITY.md), [networking](NETWORK_COMPATIBILITY.md), [reassessment](YOUTUBE_COMPATIBILITY_REASSESSMENT.md), [offline listing](OFFLINE_LISTING_INTEGRATION.md)
- **JavaScript runtime:** [security review](JS_SECURITY_REVIEW.md), [isolation](ISOLATION_PROBE.md), [QuickJS evaluator](QUICKJS_EVALUATOR.md), [integration](QUICKJS_INTEGRATION.md), [workload](EVALUATOR_WORKLOAD.md), [calibration](EVALUATOR_CALIBRATION.md), [optimization](EVALUATOR_OPTIMIZATION.md), [resource budget](EVALUATOR_RESOURCE_BUDGET.md), [EJS preprocessing](EJS_PREPROCESSING_ASSESSMENT.md), [listing workload](LISTING_RUNTIME_ASSESSMENT.md), [alternatives](JS_RUNTIME_FEASIBILITY.md), [Bellard QuickJS](BELLARD_QUICKJS_COMPARISON.md)
- **Node/V8 (debug reference only):** [build](NODE_ANDROID_BUILD.md), [qualification](NODE_ANDROID_QUALIFICATION.md), [JNI bridge](V8_JNI_BRIDGE.md), [device](V8_DEVICE_QUALIFICATION.md), [wall time](V8_WALL_TIME_DIAGNOSTIC.md)
