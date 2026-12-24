# Local Orchestrated Collaboration Rule

The previous external handoff workflow with Google AI Studio is **retired**. Neon and Carbon now operate directly inside this local workspace through **Orchestrator**.

## Permanent Directives
1. **No Handoff Prompt:**
   - Do **NOT** emit `### [HANDOFF PROMPT]` blocks at the end of responses.
2. **Direct Local Execution:**
   - Execute architectural planning, code reviews, edits, tests, and local Git operations directly inside this workspace under Orchestrator.
3. **Explicit Permissions & Boundaries:**
   - **Allowed Autonomously:**
     - Reading files, exploring workspace.
     - Running local linters, unit tests, and build commands (`./gradlew test`, `./gradlew assemble...`).
     - Installing approved packages/dependencies.
     - Fixing runtime errors, type errors, and failing tests.
     - Staging and creating local Git commits.
   - **Requires User Confirmation:**
     - Pushing commits to remote GitHub (`git push`).
     - Merging branches into `main` or `master`.
     - Deleting files or modules.
     - Initiating major architectural refactorings.
   - **Strictly Forbidden:**
     - Force-pushing (`git push --force`) to any branch.
     - Committing `.env` files, API keys, credentials, keystores, or sensitive tokens.
