---
name: Summarize Open Changes
description: Summarize the uncommitted changes in the working tree (staged, unstaged, untracked) and produce a concrete test plan for them - automated tests to run or add plus a manual QA checklist. Use when asked to summarize or sum up open/pending/working-tree changes, review what was changed, or plan how to test pending changes before committing.
---

# Summarize Open Changes

Summarize the **open changes** (the uncommitted working tree) and produce a concrete plan for
how to test them: automated tests and a manual QA checklist. Deliver everything as a chat
response using the output format below.

**Analysis only.** Never stage, commit, revert, or edit any file. The only commands you may run
are read-only git commands (`git status`, `git diff`, `git log`) and file reads. Never write the
plan to a file - the user gets it in the chat.

## Workflow

### 1. Collect the open changes

- Run `git status --porcelain`. This is the authoritative list: `M` = modified, `A` = staged
  new/modified, `??` = untracked.
- If the list is empty, answer with one line - "No open changes - the working tree is clean." -
  and stop. Do not invent a plan.
- `git diff HEAD --stat` for the overview; read the actual changes with `git diff HEAD -- <path>`
  per file. For untracked files, read the file directly (`read`), do not diff it.
- Skip paths matched by `.gitignore` and generated trees: `target/`, `dist/`, `logs/`, `cache/`,
  `tmp/`, `backup/`, `data/`, `.idea/`, `src/main/webapp/node_modules/` - unless the change there
  is clearly intentional (e.g. files under `templates/`).
- Handle these cases explicitly:
    - **Binary files changed** (media fixtures, images): list them with type `binary`; do not
      attempt to read diff content.
    - **More than ~30 changed files**: group by area and read only representative diffs; never
      paste whole diffs into the answer.
    - **Merge-conflict markers** in a changed file: flag it as blocking and start the test plan
      with "resolve the conflicts first".
    - **Untracked file**: describe what the new file does based on its content.

### 2. Classify and risk-rate every change

- Map each path to its layer/module using `docs/ARCHITECTURE.md` (presentation `ui` /
  `src/main/webapp`, module layer `core.movie` / `core.tvshow` / `core.tasks`, domain entities,
  integration `scraper` / `thirdparty` / `addon`, persistence (`core.*.connector`, Jackson data,
  `TmmStore`), CLI `cli`, tests).
- Type per file: `feature`, `bugfix`, `refactor`, `build-config`, `docs`, `tests`.
- Risk per file:
    - **High** - renamer/path handling, DB schema or `UpgradeTasks` migrations, NFO read/write
      connectors, persistence formats, threading/EDT, scraper/network code, add-on-facing API
      breaks, anything that can lose user data.
    - **Medium** - UI behavior, artwork/image handling, i18n.
    - **Low** - docs, comments, logging, tests only.

### 3. Summarize the changes

Fill in the "Open changes summary" section of the output format: a short overall paragraph plus
one table row per changed file.

### 4. Build the test plan

**Run existing tests.** Search `src/test/java` and `src/integration-test/java` for test classes
that reference the changed classes. Every command must include `-DskipTests=false`, because tests
are skipped by default (see `docs/TESTING.md`). Always give the full run plus targeted runs:

- `mvn test -DskipTests=false` - full run, required at least once before committing
- `mvn test -DskipTests=false -Dtest=<TestClass>` - targeted, one per relevant class

If no existing test covers a changed class, say "no existing tests" explicitly. **Never invent
test class names or paths** - verify each one exists before listing it. For a `refactor` with no
behavior change, state "no new tests required - regression only" and give the regression commands.

**Add/update tests.** For each `feature` or `bugfix`, name a concrete new test class under
`src/test/java/...` whose package mirrors the changed class (JUnit 4 + AssertJ per
`docs/ARCHITECTURE.md`). List its cases: the happy path plus edge cases from `docs/TESTING.md` -
empty library, corrupted or missing files, large datasets, non-ASCII / NFC-NFD file names,
Windows path separators and case sensitivity. Changes to scrapers or external services belong in
`src/integration-test/java` (MockWebServer is available).

**Manual QA.** A checkbox list of concrete, user-visible steps in the GUI (or CLI/HTTP when that
is the touched surface): action -> expected result. Add regression spot checks for the touched
feature area and a platform note per `docs/TESTING.md` (Windows / Linux / macOS, case sensitivity,
path separators).

If the changes are documentation, changelog, or build configuration only, say "no functional
testing needed" and list at most a build sanity check (`mvn package`).

## Output

```markdown
## Open changes summary

**Overall:** <1-3 sentences: what these open changes do taken together>

| Area | File | Type | What changed | Risk |
|---|---|---|---|---|
| <module> | <path> | <type> | <one line> | <High/Medium/Low> |

**Risk notes:** <one line per High/Medium risk; omit if none>

## Test plan

### Automated tests
**Run existing tests**
- `mvn test -DskipTests=false` (full run - required at least once before committing)
- `mvn test -DskipTests=false -Dtest=<TestClass>` (targeted: <why>)

**Add/update tests**
| New/updated test class | Cases | Covers |
|---|---|---|

### Manual QA
- [ ] <action -> expected result>
- [ ] ...

**Platform notes:** <Windows/Linux/macOS specifics for these changes>
```

## Style rules

- English only. Keep identifiers, file paths, and command options verbatim.
- Prefer a few precise rows over exhaustive prose; do not repeat the same sentence per file.
- If a test item only applies under a condition (e.g. a setting is enabled), say so.
- If the whole change set is trivial (docs, comments), say that plainly instead of padding the
  plan.
