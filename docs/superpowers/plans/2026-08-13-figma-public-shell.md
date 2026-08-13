# Figma Public Shell Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Align the first Helix frontend slice with the supplied Figma prototype by implementing the public landing page, auth entry pages, and the logged-in workspace shell without deleting legacy business routes.

**Architecture:** Public routes render an unauthenticated Figma-style surface. Authenticated routes continue using the existing route guards but receive a new Helix shell with prototype navigation, breadcrumb, search trigger, notifications, user menu, and credit summary. Existing page components remain as content adapters until their individual Figma slices are migrated.

**Tech Stack:** React 18, React Router 6, JavaScript, Ant Design-compatible CSS, Jest and React Testing Library.

## Global Constraints

- Do not delete old Node/Mongo routes or existing page components.
- Do not introduce a second frontend framework or copy the Figma Make Vite/TypeScript source directly.
- Public `/` must not require authentication.
- `/dashboard` and existing business routes must continue to use the current authentication guard.
- New pages consume existing navigation callbacks and do not call private backend fields.

---

### Task 1: Public prototype landing and auth pages

**Files:**
- Create: `frontend/src/pages/public/PublicLanding.js`
- Create: `frontend/src/pages/public/PublicAuth.js`
- Create: `frontend/src/pages/public/publicPages.css`
- Create: `frontend/src/pages/public/PublicLanding.test.js`
- Modify: `frontend/src/App.js`

**Interfaces:**
- `PublicLanding` receives no props and uses `useNavigate` to `/login` and `/register`.
- `LoginPage` and `RegisterPage` receive no props and navigate to `/dashboard` after local demo validation.

- [x] **Step 1: Write failing route/page tests**
- [x] **Step 2: Run focused Jest tests and verify the expected missing-module failure**
- [x] **Step 3: Implement the Figma landing hero, public template table, feature bands, auth card, and public routes**
- [x] **Step 4: Run focused tests and verify public navigation behavior**

### Task 2: Figma workspace shell

**Files:**
- Create: `frontend/src/components/layouts/HelixWorkspaceLayout.js`
- Create: `frontend/src/components/layouts/HelixWorkspaceLayout.test.js`
- Create: `frontend/src/components/layouts/helixWorkspace.css`
- Modify: `frontend/src/App.js`

**Interfaces:**
- `HelixWorkspaceLayout({ children })` renders the prototype sidebar, topbar, breadcrumb, search trigger, notification summary, user menu, and credit summary.
- Navigation keys map to current routes without changing their content components.

- [x] **Step 1: Write failing shell tests for prototype navigation and credit summary**
- [x] **Step 2: Run focused shell tests and verify failure**
- [x] **Step 3: Implement shell and route authenticated pages through it**
- [x] **Step 4: Run shell tests and the full frontend test suite**

### Task 3: Visual and build verification

**Files:**
- Modify: `frontend/src/App.css` only for global compatibility if required.

- [x] **Step 1: Run `npm test -- --watchAll=false --runInBand`**
- [x] **Step 2: Run `npm run build`**
- [x] **Step 3: Start the frontend and inspect `/`, `/login`, and `/dashboard` at desktop and mobile widths**
- [x] **Step 4: Run `git diff --check` and review that legacy routes remain present**
- [ ] **Step 5: Commit the public shell slice**
