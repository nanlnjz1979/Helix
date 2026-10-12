---
target: "Helix multi-page workbench: My Strategies, Create Backtest, Factor Research"
total_score: 24
max_score: 40
na_heuristics: 
p0_count: 0
p1_count: 1
timestamp: 2026-10-04T03-46-50Z
slug: frontend-src-pages-mystrategies-js
---
# Helix 多页面工作台评审

Method: dual-agent (A: 01a104f6-d080-7cc0-be0b-d5a2764c0ffc; B: 01a104f7-18f2-78a0-b07f-dbdfe46b7cd6)

## Design Specificity

The shared pale gray shell, white content surfaces, and navy primary actions are coherent and comfortable for a quantitative research tool. The problem is not that the colors are shared; the pages use similar visual hierarchy despite serving different tasks. Keep the shell and differentiate strategy comparison, backtest configuration, and factor discovery through their content structure and action hierarchy.

## Health Score

| Heuristic | Score | Finding |
|---|---:|---|
| Visibility of system status | 3/4 | Loading, progress, and error states exist. |
| Match to real world | 3/4 | Financial terms are natural; some technical fields lack help. |
| User control and freedom | 3/4 | Back, retry, and cancel exist; draft recovery is weak. |
| Consistency and standards | 2/4 | Shared palette, but control dimensions, radii, and density vary. |
| Error prevention | 2/4 | Backtest lacks clear final configuration review. |
| Recognition rather than recall | 2/4 | The submission area does not summarize key settings. |
| Flexibility and efficiency | 2/4 | Strategy list lacks bulk actions; card actions repeat. |
| Aesthetic and minimalist design | 3/4 | Restrained, but some pages are crowded or too wide. |
| Error recovery | 2/4 | Recovery exists; error details need clarity review. |
| Help and documentation | 2/4 | JSON and dataset version terms have limited contextual help. |
| Total | 24/40 | Acceptable; core workflows should be improved. |

## Cognitive Load and Emotional Journey

About 5 of 8 cognitive-load checks raise risk: repeated card actions, many backtest fields on one screen, advanced JSON without progressive disclosure, relying on memory before submit, and showing factor browsing and creation at once. Strategy management can feel controlled; backtest submission has cost and execution consequences and needs a deliberate review pause.

## What's Working

- The common shell is calm and does not need to be replaced.
- Strategy cards place return, drawdown, and recent run data together for scanning.
- Date coverage constraints, retries, progress, and cancellation safeguards already exist.

## Priority Issues

1. [P1] Backtest submission lacks a final review. Summarize strategy/version, dataset/version, dates, symbol count, starting capital, and points before creating a run; invalidate the quote when configuration changes. Suggested commands: /impeccable shape, /impeccable clarify. Source: frontend/src/pages/BacktestCreate.js and frontend/src/pages/backtestCreate.css.
2. [P2] The strategy page is a card wall and is weak for comparison. On wide screens use a compact table/list with one primary row action and secondary actions in a menu; retain cards on narrow screens. Suggested commands: /impeccable layout, /impeccable distill. Source: frontend/src/pages/MyStrategies.js and frontend/src/pages/myStrategies.css.
3. [P2] Factor discovery and factor creation compete on the first screen. Make the factor library the default view and open the editor through an explicit create action, preserving an easy path for side-by-side work. Suggested command: /impeccable shape. Source: frontend/src/pages/FactorResearch.js and frontend/src/pages/FactorResearch.css.
4. [P2] Shared control grammar and text legibility drift. Unify field height, radii, borders, focus states, and content spacing without forcing identical page layouts; inspect small/low-contrast labels. Suggested commands: /impeccable extract, /impeccable typeset.

## Detector and Browser Evidence

The bundled CLI scan returned 0 findings for MyStrategies.js, BacktestCreate.js, and FactorResearch.js. Injected browser detector summaries reported 8 warning groups on /my-strategies, 7 on /backtest, and 7 on /factors. Findings included layout-transition, undersized-ui-text, low-contrast, overused-font, cramped-padding, and skipped-heading. The strategy route included 10px labels and reported contrast ratios of 2.3:1 and 3.4:1. Factor heading hierarchy skipped from h2 to h5. Overlay-generated text-occlusion entries quoting detector labels were false positives. No page errors were captured; React Router future-flag warnings were unrelated. The overlay ran headlessly and was not presented in the user's Human tab. The critique-owned live server on port 8400 was stopped.

## Persona Red Flags

- Alex (power user): repeated per-card actions and no bulk operations slow strategy maintenance as the library grows.
- Jordan (first-time user): strategy entry terminology, JSON parameters, and manual symbols assume quantitative-tool familiarity.
- Sam (accessibility user): small, low-contrast secondary labels need contrast and zoom verification; no complete WCAG audit was run.

## Minor Observations

Constrain the backtest form width on wide screens. Provide a clear full-value/copy affordance for factor hashes. Keep the semantic distinction between a real 0.00% result and missing data shown as --.

## Questions to Consider

- Is the strategy list primarily for management or performance comparison before selecting a backtest?
- Should the backtest screen summarize the selected data, strategy, and point cost before execution?
- Should factor research open on discovery or formula authoring?
