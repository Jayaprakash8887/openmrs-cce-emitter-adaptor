# OpenMRS CCE Emitter Adaptor

## Overview

The **OpenMRS CCE Emitter Adaptor** is a **Spring Boot 4.2 / Java 21** microservice that polls OpenMRS APIs for resource changes (CREATE/UPDATE events) and forwards them to **OpenHIM**, where a downstream mediator wraps and routes events to CCE.

It uses **polling** because OpenMRS does not support FHIR Subscriptions:
- **FHIR R4 API** (`_lastUpdated` queries) for all resource types including Orders (via `ServiceRequest`/`MedicationRequest`) and Visits (via tagged `Encounter`)

**Beckn mode (Sygnal, implemented on `sygnal-actions`, not yet tested against real onix).** On this branch the emitter runs in Beckn mode by default (`OPENMRS_EMITTER_TARGET=beckn`): instead of FHIR to OpenHIM, it sends every resource to the HIE as the Sygnal action `sygnal/event/report`, through its own Sygnal onix adapter (`onix-openmrs`); the HIE passes it on to CCE. The payload is one `sygnal:CoordinationEvent`, extended in the CCE profile of Sygnal v3.0 so that it holds the FHIR resource directly (since 2026-11-23; no `cce:` type, no `eventAttributes` bag). Referrals and their outcomes still go straight to Spice as standard Beckn messages (`update` / `on_status` through `openmrs-onix`), unchanged. Set `OPENMRS_EMITTER_TARGET=openhim` to keep today's OpenHIM path, unchanged. See [docs/beckn-integration.md](docs/beckn-integration.md).

## Tech Stack

| Technology | Version | Purpose |
|-----------|---------|---------|
| Java | 21 LTS | Runtime |
| Spring Boot | 4.0.x | Application framework |
| Gradle | 9.x (Groovy DSL) | Build tool |
| HAPI FHIR | 9.0.0 | FHIR R4 parsing & client |
| Jackson | 3.x | JSON, with Jackson 3's own defaults (see [architecture §4](docs/architecture.md#4-technology-stack)) |
| Micrometer + Prometheus | — | Metrics & monitoring |
| WireMock | 3.13.x | Integration test stubs |

## Quick Start

```bash
# Build
./gradlew clean build

# Run
./gradlew bootRun --args='--spring.profiles.active=local'

# Health check
curl -s http://localhost:8080/actuator/health | jq
```

## Architecture

```
OpenMRS Instance ──(FHIR R4 API)──► ★ OpenMRS Emitter Adaptor ★
                                                     │
                                                     │ HTTP POST (FHIR JSON)
                                                     ▼
                                            OpenHIM → CCE Collector → Kafka
```

### Key Components

| Component | Description |
|-----------|-------------|
| `FhirPollerService` | `@Scheduled` — polls FHIR API using `_lastUpdated` |
| `ForwardingEngine` | Forwards to OpenHIM with retry, auth, and short-circuit on non-retriable 4xx |
| `CheckpointStore` | Persists poll timestamps (file-based); bumps saved checkpoint by +1s to work around OpenMRS fhir2 `gt` second-boundary inclusivity |
| `OrderRevisionResolver` | Suppresses OpenMRS discontinue tombstones (`status=stopped|revoked` rows that are pure revisions of an active order) and optionally re-emits the prior order |
| `OrderIdentifierEnricher` | (a) Re-injects the OpenMRS `accessionNumber` (stripped by fhir2) as an `identifier[]` entry on outgoing `ServiceRequest` / `MedicationRequest`. (b) When the order's `orderType.display` matches the configured referral name (default `Referral`) and `status` is `completed` or `revoked`, classifies the resource as a **referral response** by adding a `category` coding, populating `basedOn` with a logical reference to the placer's ServiceRequest id (sourced from `accessionNumber`), and optionally flipping `intent` to `filler-order` |
| `PatientReferenceRewriter` | Rewrites `Patient/{uuid}` references to `Patient/{national-id}` on every outgoing resource |
| `NationalIdResolver` | Resolves OpenMRS Patient UUID → `national-id` via the FHIR Patient API, with in-memory TTL cache |
| `AuthService` | Centralizes Basic / Bearer / OAuth2 / JWT / custom-token auth header construction for OpenMRS and OpenHIM |
| `EmitterProperties` | `@ConfigurationProperties` — type-safe config |

## Project Structure

```
src/main/java/org/openphc/cce/emitter/
├── OpenmrsCceEmitterAdaptorApplication.java
├── config/
│   ├── EmitterProperties.java
│   ├── FhirConfig.java
│   ├── LoggingFilter.java
│   ├── ObservabilityConfig.java
│   ├── RestClientConfig.java
│   └── SchedulingConfig.java
├── service/
│   ├── AuthService.java
│   ├── CheckpointStore.java
│   ├── FhirPollerService.java
│   ├── ForwardingEngine.java
│   ├── ForwardResult.java
│   ├── NationalIdResolver.java
│   ├── OrderIdentifierEnricher.java
│   ├── OrderRevisionResolver.java
│   └── PatientReferenceRewriter.java
└── model/
    └── PollCheckpoint.java
```

## Documentation

| Document | Description |
|----------|-------------|
| [Architecture](docs/architecture.md) | System context, component design, API selection |
| [Configuration Guide](docs/configuration-guide.md) | All properties, env vars, examples |
| [Deployment Guide](docs/deployment-guide.md) | Build, Docker, checklist |
| [API Reference](docs/api-reference.md) | Actuator endpoints, metrics, consumed APIs |
| [Operations Runbook](docs/operations-runbook.md) | Troubleshooting, alerts, monitoring |
| [Beckn Integration](docs/beckn-integration.md) | Beckn mode (CCE leg: Sygnal `sygnal/event/report`; Spice legs: Beckn): flows, messages, settings |

## Key Environment Variables

| Variable | Default | Description |
|----------|---------|-------------|
| `OPENMRS_BASE_URL` | `http://localhost:8080/openmrs` | OpenMRS instance URL |
| `OPENMRS_AUTH_TYPE` | `basic` | `basic`, `bearer`, or `oauth2` |
| `OPENHIM_BASE_URL` | `http://localhost:5001/fhir` | OpenHIM target URL |
| `POLLING_FHIR_INTERVAL_SECONDS` | `30` | FHIR poll interval |
| `CHECKPOINT_FILE_PATH` | `./data/checkpoints.json` | Checkpoint persistence |