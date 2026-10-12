# Helix Katalon Studio tests

This project contains the administrator strategy-category end-to-end case:

`Test Cases/Admin/TC-Admin-Create-Strategy-Category`

Set `HELIX_ADMIN_EMAIL` and `HELIX_ADMIN_PASSWORD` as secure environment variables or Studio profile values before running. `HELIX_BASE_URL` defaults to `http://127.0.0.1:3002`; `KATALON_CATEGORY_PREFIX` defaults to `Katalon自动化分类`.

The test deliberately keeps the created category for later review. It does not store credentials in source files.

Katalon Studio can run the suite interactively. Headless execution requires a separately licensed Katalon Runtime Engine and an API key, for example:

```text
katalonc -noSplash -runMode=console \
  -projectPath="/Users/nan/git/Helix/katalon/Helix Katalon Tests.prj" \
  -testSuitePath="Test Suites/Admin/TS-Admin-Strategy-Category" \
  -executionProfile="default" \
  -browserType="Chrome" \
  -apiKey="$KATALON_API_KEY" \
  -report.folderPath="Reports/admin-strategy-category"
```
