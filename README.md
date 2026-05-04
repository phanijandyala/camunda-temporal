# BPMN Migration Studio

Assessment-first Camunda BPM to Temporal migration MVP implemented with Java and Spring Boot.

## Architecture

### Assessment-First Platform

![Assessment-First BPMN to Temporal Migration Platform](docs/assessment-first-bpmn-to-temporal-migration-platform.png)

This view shows the original assessment-first product architecture: a client-facing migration cockpit on top of a Spring Boot API and a core migration engine that handles project intake, asset discovery, canonical BPMN modeling, code intelligence, scoring, compatibility analysis, Temporal Java code generation, guided human resolution, and final delivery through download or Git commit. It also shows the supporting storage, external integrations, and the cloud SaaS plus enterprise self-hosted deployment model.

### Temporal-First Detailed View

![Temporal-First BPMN Migration Platform Detailed Architecture](docs/temporal-first-bpmn-migration-platform-detailed.png)

This detailed Temporal-first redesign removes the traditional application database for migration state and models the end-to-end system in Temporal. The diagram shows a stateless UI/API layer, a central Temporal control plane, root and child workflows, workflow execution stages, activity retry behavior, and external artifact stores such as Git and object storage. Every user-visible step is represented as workflow state, an activity, a signal, an update, or a query, giving full operational visibility through event history, search attributes, and Temporal Web UI.

### Temporal-First Executive View

![Temporal-First BPMN Migration Platform Executive Architecture](docs/temporal-first-bpmn-migration-platform-executive.png)

This executive view simplifies the same Temporal-first design into a strategy-level picture. It highlights the main business flow from repository intake to discovery, assessment, conversion, human review, and delivery, with Temporal as the orchestration system of record. The focus here is the absence of a traditional project/status database, built-in retry and failure recovery, human review as part of the workflow, and support for both cloud and enterprise self-hosted deployment.

### Temporal-First C4 View

![Temporal-First BPMN Migration Platform C4 Architecture](docs/temporal-first-bpmn-migration-platform-c4.png)

This C4-style architecture view breaks the Temporal-first platform into system context, container view, component view, and key interactions. It shows a thin stateless Spring Boot API, a worker service for activities, Temporal workflows for orchestration, and external Git/object storage for artifacts. It is the best diagram for reviewing how responsibilities are split across the UI, API, workers, Temporal cluster, and external systems without introducing a separate application database.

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
