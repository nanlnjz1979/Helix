# Playwright Strategy Category Lifecycle Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Extend the existing Helix browser test to cover administrator login, strategy-category creation, persistence, deletion, and report generation.

**Architecture:** Keep the existing CommonJS Playwright E2E convention and real browser flow. Generate a unique category per run, assert the create and delete HTTP responses, and delete only the category created by the test.

**Tech Stack:** Playwright Test, Chromium, Helix Vite frontend, Java API.

## Global Constraints

- Credentials are supplied only through `HELIX_E2E_ADMIN_EMAIL` and `HELIX_E2E_ADMIN_PASSWORD`.
- The test must not delete or mutate pre-existing categories.
- The existing Playwright HTML reporter remains the report mechanism.

### Task 1: Add category deletion to the lifecycle test

**Files:**
- Modify: `frontend/e2e/admin-strategy-category.spec.js`

- [ ] After refresh persistence is verified, locate the row containing the generated category name.
- [ ] Click that row's delete action, confirm the Ant Design confirmation prompt, and assert the exact category DELETE request returns `204`.
- [ ] Assert the deletion toast, absence from the table, and absence after a final reload.

### Task 2: Verify and report

**Files:**
- Output: `frontend/playwright-report/`

- [ ] Run the targeted Playwright test with the supplied credentials from environment variables.
- [ ] Confirm the result count and inspect the generated HTML report path.
- [ ] Run syntax, diff, and credential-persistence checks.
