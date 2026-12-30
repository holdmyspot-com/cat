---
agents: ["main", "subagents"]
---
# Project Rule Routing

## Design Goals

- Route each project-specific reader decision directly to its authoritative rule before the reader takes the governed
	action.
- Keep project routes narrow enough that unrelated work does not receive policy it cannot apply.

## Guidance

When changing an API, configuration entry, file format, data structure, command, or documented procedure, or writing
documentation or a code comment that describes an earlier contract, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/contract-maintenance.md`.

When writing or editing documentation for a function or method, command, configuration entry, or user-facing workflow,
lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/documentation.md`.

When writing or changing code, comments, tests, commit messages or shipped text, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/plan-references.md`.

Before asking the user about, or deciding, how CAT handles a security gap or platform support, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/product-decisions.md`.

Before constructing or running a Maven command in this project, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`, then `${CAT_PROJECT_ROOT}/.cat/rules/include/maven.md`.

Before pushing integrated work, or starting or rerunning a hosted Build, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`.

Before preparing, reusing, or launching a sandboxed test environment for this project, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/test-cache-access.md`.

When writing or changing a file under `client/common/` or `.cat/rules/common/`, adding, changing, or fixing functionality
for one harness, designing common or harness-specific modules, or deciding whether code should be shared, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/architecture.md`.

When writing or changing code, a build file or a launch option of this project, including a test, that looks up or
invokes a type, function, method, field, or module by a name at runtime, overrides access control to reach a
non-public member, adds an `opens` directive or a `--add-opens` option, or needs non-public behavior of another
package or module, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/java-modules/reflection.md`.

When deciding whether guidance that a confirmed failure involves is user-owned, treat the plugin source in this
repository as user-owned guidance, because its user is that plugin's developer.

Before recording guidance that should persist, such as a user ruling, a correction, a lesson or a working practice,
lazy load `${CAT_PLUGIN_ROOT}/rules/include/common/persistent-guidance-placement.md`, then place it by the widest
audience it serves:
- the current user only: a preference or decision of this user in the user rule directory, `${CAT_USER_RULES}`, and a
	fact about this user's machine, accounts or secrets that no rule can carry in the harness's memory;
- the user and the team that develops this project, such as its source, build, release or tests: a project rule under
	`.cat/rules/`, or `plan.md` when it governs the plan's execution, such as a gate's order or reruns;
- the user, the team and the people who install CAT in their own projects: CAT's shipped rules under
	`client/common/rules`, or a harness's rules when only that harness is affected.

Never put a team or end-user lesson only in the harness's memory.

When creating or revising a Git commit message, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/commit-messages.md`.

When a CAT workflow creates, retains, hands off, or cleans up uncommitted state or evidence, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/workflow-temporary-resources.md`.

When defining or changing a skill's frontmatter `description`, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/skill-routing.md`.

When defining, writing, parsing, reading, or processing JSON, JSONL, or YAML that this project owns, including Markdown
frontmatter, writing a key-value pair in project-owned Markdown, or naming a regression scenario or its assertions, lazy
load `${CAT_PROJECT_ROOT}/.cat/rules/include/data.md`.

When changing a plugin installer that migrates persisted plugin data or a runtime assumption about that data, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/plugin-data-migration.md`.

Before rebuilding, reinstalling, refreshing, publishing, or validating a plugin distribution or cache; before editing a
file in an installed plugin cache or using a changed shipped command, hook, prompt, or configuration; or when a task
needs one of this project's helper CLIs, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/plugin-artifacts.md`.

When writing a path reference into a file that ships in a plugin artifact, such as plugin code, a hook, a
launcher, or a packaged rule, or changing which files distribution assembly packages, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/plugin-artifacts/packaged-content.md`.

When changing a plugin manifest, or what a hook, launcher, or command returns to its harness,
including its output, response, or exit code, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/plugin-artifacts/harness-contracts.md`.

When a release is requested, and before pushing a release tag, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/release-workflow.md`.

The user authorizes cancelling any GitHub Actions run or job of this project's repository without asking first, for
example a queued Build run for a commit that a newer push replaced (ruling of 2026-12-03). Say in your next reply which
runs you cancelled and why.

The user authorizes pushing new commits to the `v1.0` branch on GitHub without asking first, once the full local build,
gate 1 of `plan.md`, has passed for the commit that you push (ruling of 2026-12-30). Say in your next reply what you
pushed. This does not cover a force-push, deleting a branch, pushing any other branch or tag, or publishing a release:
ask before each of these.

The user authorizes pushing a `debug/` branch to GitHub to start a remote debug session of the Build workflow, and
deleting that branch afterwards, without asking first (ruling of 2026-12-30). This covers only branches that you created
for your own debugging. Say in your next reply which branch you pushed or deleted.

Do not stop, pause or delay work because a usage window looks nearly used up, and do not write a script that does so.
This project's model requests go through a load balancer, so another account can take the next request even when the
account that a usage reading describes is almost out (ruling of 2026-12-29). Stop or wait only when a request is
actually refused. When you delegate work that starts model sessions, state this in the brief.

When writing or changing how a CLI program, script, launcher or tool that this project ships parses its arguments or
reports a usage error, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/cli-arguments.md`.

When writing code, a command, a hook, or a rule instruction that passes an argument to this project's launcher,
lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/jlink-launchers/launcher-arguments.md`.

When evaluating or adopting a newly available Codex model, or changing this project's Codex supported-model
configuration or Codex-facing prompts or rules, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/codex/model-guidance-review.md`.

Before delegating work in this project, writing a brief for a delegate, or writing design text for work that a delegate
will implement, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/delegation.md`.

When writing, changing, or reviewing a Bats test, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/bats-testing.md`.

When writing, changing or reviewing a test that reads a project file, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/project-file-tests.md`.

Before running, scripting, or reviewing an end-to-end optimizer scenario, a live probe, or a screen of a prompt, or when
choosing the model on which a prompt is screened, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/prompt-optimization.md`.

When designing, changing, or reviewing how CAT delivers guidance to an agent session, including rule routing, session
start text, a hook, a runner or session-request launch, and the output of a read tool, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/guidance-delivery.md`.
