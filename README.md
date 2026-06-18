# Market Data Service

Market Data Service provides canonical market reference data and historical market information for the platform.

## Stack

- Java 25
- Spring Boot
- Maven
- PostgreSQL
- Flyway
- JPA plus Spring JDBC for explicit SQL paths
- JUnit 5, AssertJ, Spring Boot Test, and Testcontainers PostgreSQL

## Project structure

```text
src/main/java/com/lamprino/marketdata
  api/            HTTP API boundaries
  application/    use-case orchestration
  domain/         domain model, repositories, services, policies
  persistence/    JPA, JDBC, and migration-related adapters
  provider/       Data Provider adapters
  config/         Spring configuration
```

The service currently exposes local PostgreSQL-backed Financial Instrument catalog reads:

```text
GET /instruments/search?q={query}&limit={limit}
GET /instruments/lookup?isin={isin}
GET /instruments/lookup?venue_code={venue_code}&symbol={symbol}
GET /instruments/lookup?provider={provider}&provider_identifier={provider_identifier}
GET /instruments/{instrument_id}
GET /instruments/{instrument_id}/listings
GET /listings/{listing_id}/prices/latest
GET /listings/{listing_id}/prices?from={from}&to={to}&interval=daily
GET /instruments/{instrument_id}/prices/latest
GET /instruments/{instrument_id}/prices?from={from}&to={to}&interval=daily
POST /ingestion/manual/observed-prices
```

Read APIs serve canonical local database records only and do not call external Data Providers synchronously. The manual ingestion endpoint is an explicit maintainer trigger for fetching daily Observed Prices from configured Data Provider adapters and persisting the winning provider's normalized facts locally.

## Requirements

- JDK 25
- Maven 3.9+ (or the included Maven Wrapper)
- Docker, for local PostgreSQL and Testcontainers-based integration tests

## Local PostgreSQL

Start PostgreSQL:

```sh
docker compose up -d postgres
```

Stop it:

```sh
docker compose down
```

Remove the local database volume:

```sh
docker compose down -v
```

Default local database settings:

| Setting | Value |
| --- | --- |
| Database | `market_data` |
| Username | `market_data` |
| Password | `market_data` |
| JDBC URL | `jdbc:postgresql://localhost:5432/market_data` |

## Build and test

Build from a clean checkout:

```sh
./mvnw clean verify
```

Run integration tests with Testcontainers PostgreSQL:

```sh
./mvnw verify -Pintegration-tests
```

Run the application against the local PostgreSQL instance:

```sh
SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run
```

Health and PostgreSQL-backed readiness checks are available at:

```text
GET /actuator/health
GET /actuator/health/liveness
GET /actuator/health/readiness
```

The `local` profile reads these optional environment variables:

- `MARKET_DATA_DB_URL`
- `MARKET_DATA_DB_USERNAME`
- `MARKET_DATA_DB_PASSWORD`

Provider configuration is environment-driven:

- `YAHOO_FINANCE_BASE_URL` defaults to `https://query1.finance.yahoo.com`
- `ALPHA_VANTAGE_BASE_URL` defaults to `https://www.alphavantage.co`
- `ALPHA_VANTAGE_API_KEY` is required when Alpha Vantage fallback is used
- `ALPHA_VANTAGE_OUTPUT_SIZE` defaults to `compact`

Manual Observed Price ingestion for one known Listing:

```sh
curl -X POST http://localhost:8080/ingestion/manual/observed-prices \
  -H 'Content-Type: application/json' \
  -d '{
    "financial_instrument_id": "11111111-1111-1111-1111-111111111111",
    "listing_id": "22222222-2222-2222-2222-222222222222",
    "provider_identifier": "VWCE.DE",
    "from": "2026-05-01",
    "to": "2026-05-31"
  }'
```

Verify persisted Observed Prices through the local read API:

```text
GET /listings/{listing_id}/prices?from=2026-05-01&to=2026-05-31&interval=daily
```

## Docker image

Build the service container:

```sh
docker build -t market-data-service .
```

Run the service container on the host network against local PostgreSQL:

```sh
docker run --rm --network host \
  -e SPRING_PROFILES_ACTIVE=local \
  market-data-service
```

## Flyway migrations

Flyway is configured to load migrations from:

```text
src/main/resources/db/migration
```

The initial v1 schema creates the local Financial Instrument catalog tables used by the read APIs:

- `financial_instrument`
- `venue`
- `listing`
- `data_provider`
- `provider_identifier`
