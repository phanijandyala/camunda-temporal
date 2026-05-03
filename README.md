# BPMN Migration Studio

Assessment-first Camunda BPM to Temporal migration MVP implemented with Java and Spring Boot.

## Architecture

![Assessment-First BPMN to Temporal Migration Platform](docs/assessment-first-bpmn-to-temporal-migration-platform.png)

Place the exported architecture image at `docs/assessment-first-bpmn-to-temporal-migration-platform.png` so it renders in GitHub and other Markdown viewers.

## Run

```bash
mvn spring-boot:run
```

The app serves the UI and APIs on `http://localhost:3000` by default.

## Test

```bash
mvn test
```

## What This MVP Implements

- `.zip` project upload with server-side archive scan
- automatic BPMN and code discovery with a process selector in the UI
- Camunda-first BPMN parsing with an adapter-friendly internal model
- structural + code-aware migration scoring
- findings and guided resolution items
- generated Temporal Java scaffold
- downloadable `.zip` migration bundle
- local Git export into a target repository path

## Delivery Notes

`Commit to Git` writes the generated bundle into:

```text
migration-output/<bundle-name>/
```

inside a local repository path that the server can access.

For safety, Git export is limited to directories inside:

- the current workspace
- the system temp directory

You can override that with the Spring property `migration.git.allowed-roots` or the environment variable `MIGRATION_GIT_ALLOWED_ROOTS`.

## Packaging Direction

The codebase is split into:

- `src/main/java/...` for analysis, scoring, conversion, and delivery services
- `src/main/resources/static/...` for the client-facing UI
- `src/test/java/...` for service-level tests

That keeps the core migration pipeline reusable for:

- hosted SaaS deployment
- self-hosted deployment in a customer VPC or datacenter
