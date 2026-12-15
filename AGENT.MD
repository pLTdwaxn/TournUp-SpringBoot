# TournUp architecture

Kotlin / Java 21, Spring Boot MVC, Spring Security, JPA, PostgreSQL,
Flyway migrations, and Hibernate Envers auditing. Gradle Kotlin DSL builds the project.

## Application structure

The base package is `src/main/kotlin/com/abeesmall/tournup/`.
Domain code is organised by responsibility, then by resource.

| Directory | Responsibility |
| --- | --- |
| `config/` | Spring Data REST configuration and write handling, plus settings discovery |
| `controller/` | API and app discovery, plus specialised HTTP endpoints |
| `ui/` | App catalogue loading, manifest validation, and startup link resolution |
| `service/` | Transactional domain operations |
| `model/` | JPA entities, persistence invariants, and public identifiers |
| `repository/` | Persistence queries and repository API exposure |
| `dto/` | Selected API data types |
| `validation/` | Shared validation annotations and constraints |
| `auth/`, `security/` | Authentication adapters, sessions, CSRF, and permission rules |
| `audit/` | Envers revisions and actor attribution |
| `catalog/` | Tenant, domain, and database-binding lookup in a separate catalog database |
| `tenancy/` | Tenant resolution, connection pools, Hibernate routing, and migrations |
| `credentials/` | Database credential resolution, including the OpenBao adapter |

## Key boundaries

- Tenant data lives in separate databases accessed through dedicated database roles.
  Resolve the authenticated tenant's catalog binding before selecting its connections.
- Credential references identify secrets that are resolved separately from catalog metadata.
- `GET /api` discovers `/api/apps`, `/api/data`, and club settings when permitted.
- Spring Data REST serves explicitly annotated repositories under `/api/data` using HAL.
  Start a new resource with an entity, migration, and repository. Export it with
  `@RepositoryRestResource` and follow the existing public identifier conventions.
- `/api/apps` supplies YAML-defined apps, menus, pages, layouts, components, and actions.
  `pages/record-detail.yml` owns shared record detail content and resource-specific overrides.
- Spring Security enforces endpoint permissions. The app manifest filters action visibility.
- Hibernate Envers records revisions for audited entities and attributes them to the current actor.

## Other key paths

- `src/main/resources/db/migration/` holds tenant migrations. `db/catalog/` and `db/seed/` hold catalog migrations and seed SQL.
- `src/main/resources/application*.properties` holds Spring profile configuration.
- `src/test/kotlin/` mirrors the application packages. PostgreSQL integration tests use Testcontainers.
- `src/tools/` contains command-line tools, including the `seedTournaments` Gradle task.
- `compose.dev.yaml` runs local PostgreSQL for native application development.
- `compose.yaml`, `compose.openbao-preview.yaml`, and `deploy/` configure deployment and OpenBao Agent.
- `.github/workflows/build.yml` runs CI and publishes container images.

## Working conventions

Reuse shared resource/query/response infrastructure when adding models. Keep domain
rules explicit, UI metadata off ORM entities, and permission checks on the server.
Do not add compatibility aliases unless requested. Keep changes small and reviewable.
Never commit secrets or print local credential files.

Compile with `./gradlew testClasses`; run tests with `./gradlew test` or select suites
using `--tests '<fully.qualified.TestClass>'`. PostgreSQL integration tests require Docker.
