# Helix Research IDE Redesign

## Status

Visual direction selected: Quant Research IDE. First implementation phase: My Strategies. The right-side work area is in scope; left navigation structure and business behavior remain unchanged.

## Product Context

Helix serves individual quantitative researchers and professional quantitative teams. The reviewed workbench surfaces support strategy management, backtest configuration, and factor research through typed API clients. The current environment's data provenance is unverified, so the interface must not imply live or production-verified data.

## Direction

Treat the right-side content area as a dedicated research workspace rather than a stack of dashboard cards. Use a graphite work surface, lighter neutral data panes, and distinct mint, amber, and coral signal roles. Separate regions with precise dividers and pane boundaries; avoid card grids, decorative gradients, glow, and unsupported charts. Use the existing system sans stack for Chinese interface copy and a system monospace stack for identifiers and numeric values. Keep labels and controls readable at fixed sizes.

The shared IDE grammar carries across the three pages, while each page keeps a task-specific structure: an indexed strategy register, a backtest configuration workspace, and a factor editor/results workspace. Keep the existing left navigation and its interactions intact. The right-side top bar may adopt the new surface colors, but its breadcrumb, account, notification, and navigation behavior do not change.

## Phase 1: My Strategies

Replace the repeated strategy-card grid with a dense, scannable register. Keep the page title, descriptive copy, status filters and counts, sort options, pagination, API-backed fields, and all current destinations and actions. Use an IDE-like status/project rail for the existing status filters and a central row-based index for strategy records; do not add project grouping or selection behavior that the API does not support.

Each record retains its strategy name and description, status, latest return, maximum drawdown, annualized return, latest backtest time, and update time. Preserve the current financial color semantics and numeric formatting. A missing value remains distinct from a real zero. Keep run-backtest as the primary row action; preserve edit, view-result, publish-template, create, clone, and overview actions through clear row or page controls. Secondary actions may move into an accessible overflow menu, but none are removed.

Preserve loading, retryable error, empty, filtered-empty, and pagination states. At narrow widths, convert rows into compact labeled records with the same hierarchy and actions; do not force an unreadable wide table or reintroduce floating summary cards. The selected IDE direction must read as a visual change, not merely a color swap.

## Later Phases

After phase 1 is implemented and verified, apply the same visual grammar to BacktestCreate and FactorResearch in separate steps. Keep their forms, validation, quotes, run lifecycle, factor library, formula authoring, and result semantics intact. Do not introduce a final-review flow, bulk actions, collaboration features, or new backend/API behavior in this redesign.

## Data And Failure Behavior

Continue using `typedStrategyClient.list()` and its existing response fields. Never add synthetic strategy records to make the register look full. If sample content is needed for visual testing, label it as test-only and keep it out of production behavior. Preserve error details and retry behavior; unavailable values must not be presented as successful results.

## Acceptance Checks

- Left navigation and existing route destinations behave exactly as before.
- Strategy loading, retry, filtering, sorting, pagination, row navigation, backtest launch, result navigation, and template publishing remain covered.
- The strategy page no longer presents one repeated card per strategy and remains usable at desktop, tablet, and mobile widths.
- Keyboard focus, visible status labels, contrast, and numeric legibility are verified.
- Existing MyStrategies tests pass; add focused tests for any changed semantics and run a production build plus responsive browser checks.

## Direction Contract

THESIS: Make the research worklist the product, not a wall of summary cards; refuse the generic dashboard arrangement.

OWN-WORLD: A graphite IDE work surface, light neutral data panes, mint/amber/coral state colors, precise pane dividers, system sans labels, and monospaced identifiers and values; no glow or card grid.

STORY: Find a strategy, read its actual status and available results, then open, backtest, or publish it using the existing actions.

FIRST VIEWPORT: Keep the title and page actions at the top; place existing status filters and counts in a narrow left rail; use the remaining width for aligned strategy rows showing name, status, three available return measures, last backtest, update time, and row actions.

FORM: Quant Research IDE, second of the safer-register hand; seed key c79d820b.

FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance
