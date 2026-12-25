# Build

## GitHub Actions (APK)
1. Make sure `.github/workflows/zip-build.yml` has the content of `ZIP-BUILD-WORKFLOW.yml`.
2. Upload `Forge3D-Studio-Complete.zip` to the repository root and commit. The workflow overwrites source files with the ZIP contents.
3. Open the Actions tab. On success, download the `Forge3D-Studio-debug-apk` artifact.
4. On failure, copy the log lines containing `error:` or `e:`.

## Local
- App and engine tests: `./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug` (JDK 17 and Android SDK).
- MCP server: `cd mcp-server && npm ci && npm run build && npm test`.
