# Run Context Template

Copy this into `<artifact-dir>/run-context.md` and fill it before testing.

## Repo

| Field | Value |
| --- | --- |
| Repo root | `<repo-root>` |
| Commit | `<git-commit-sha>` |
| Branch | `<git-branch>` |
| APK under test | `<apk-path>` |
| Baseline APK | `<baseline-apk>` or `not used` |
| Package | `com.eglepaw.app` |
| Content authority | `com.eglepaw.app` |
| Automation service | `com.eglepaw.app/.service.EglepawAccessibilityService` |
| Notification listener | `com.eglepaw.app/.service.EglepawNotificationListener` |
| Artifact directory | `<artifact-dir>` |

## Target

| Field | Value |
| --- | --- |
| Serial | `<adb-serial>` |
| API level | `<api-level>` |
| Android release | `<android-release>` |
| User ID | `<android-user-id>` |
| Display size | `<display-size>` |

## Credentials

Do not paste secret values.

| Credential | Present? | Source label |
| --- | --- | --- |
| OpenAI key | yes/no | `<openai-api-key-env>` |
| Baseline APK | yes/no | `<baseline-apk>` |

## Interaction Notes

| Field | Value |
| --- | --- |
| Methods used | APIs/RPC/content provider/local transport/reverse transport/UI automation |
| Credential state | preexisting/injected for run/not used |
| State cleanup needed | yes/no and short note |
