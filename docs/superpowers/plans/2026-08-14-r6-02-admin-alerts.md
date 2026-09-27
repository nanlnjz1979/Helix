# R6-02 Admin Alerts Implementation Plan

1. Freeze the read-only alert contract and stable severity/code fields in OpenAPI.
2. Derive alerts from `AdminOverviewService`, add permission enforcement and MockMvc/unit tests.
3. Add the administrator alert page, API client, navigation route and UI state tests.
4. Synchronize current design/iteration/prototype docs and run Java, frontend, build, OpenAPI and diff checks.
