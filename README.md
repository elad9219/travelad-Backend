# Travelad — Backend

[![Backend CI](https://github.com/elad9219/travelad-Backend/actions/workflows/backend-ci.yml/badge.svg)](https://github.com/elad9219/travelad-Backend/actions/workflows/backend-ci.yml)

A Java 21 and Spring Boot travel discovery API that combines destination information, current weather, attractions, illustrative flights, and hotel discovery into a unified travel planning experience.

[Live Demo](https://travelad.vercel.app/) · [Frontend Repository](https://github.com/elad9219/travelad-Frontend) · [API Documentation](https://travelad.runmydocker-app.com/swagger-ui.html) · [Technical Video](https://www.youtube.com/watch?v=bHFkiX9EYZc) · [Portfolio](https://eladt-portfolio.vercel.app/)

> This repository contains the public portfolio demo of Travelad. It is not a live booking platform or the separate production application.

## Features

- Worldwide destination discovery using Google Places.
- City-to-airport resolution using an expanded IATA index.
- Simulated one-way and round-trip flight searches with configurable dates and passengers.
- Hotel discovery using a local catalog and illustrative pricing.
- Attraction discovery using Geoapify and OpenStreetMap data, enhanced with Wikimedia imagery.
- Current weather integration with WeatherAPI.
- Persistent destination and attraction caching in PostgreSQL.
- Redis-backed recent search history and request quota management.
- Input validation, bounded external requests, controlled retries, and graceful degradation.

## Screenshots

### Homepage

![Travelad destination search](docs/images/homepage.png)

### Destination dashboard

![Travelad dashboard for Paris](docs/images/destination-dashboard.png)

### Advanced flight search

![Advanced flight search and simulated flight results](docs/images/flight-search.png)

### Hotel discovery

![Hotel catalog and advanced hotel search](docs/images/hotel-search.png)

### Attractions

![Paris attractions and landmark photography](docs/images/attractions.png)

## Architecture

```mermaid
flowchart TD
    UI[React frontend] --> API[Spring Boot REST API]
    API --> DB[(PostgreSQL)]
    API --> Redis[(Redis)]
    API --> Providers[External travel data providers]
    API --> Demo[Flight simulator and hotel catalog]
```

The backend follows a controller-service-repository architecture. External provider integrations and simulated travel services are separated from HTTP controllers and persistence.

### Technology

| Technology | Purpose |
| --- | --- |
| Java 21 | Application runtime |
| Spring Boot 4.1.2 | Backend framework |
| Spring MVC | REST API |
| Spring Data JPA / Hibernate | Persistence |
| PostgreSQL | Persistent application data and caches |
| Redis | Search history and quota counters |
| OpenAPI / springdoc | Interactive API documentation |
| Maven | Dependency management and builds |
| JUnit / Mockito | Automated testing |
| Docker | Containerized deployment |
| GitHub Actions | Continuous integration |

### External services

| Service | Usage |
| --- | --- |
| Google Places | Destination lookup |
| Google Maps | Map presentation in the frontend |
| Geoapify / OpenStreetMap | Attraction discovery |
| Wikimedia | Destination and attraction imagery |
| WeatherAPI | Current weather |

## Local setup

### Requirements

- Java 21
- Docker Desktop or Docker Engine with Compose
- Valid API keys for the external providers

Clone the backend:

```bash
git clone https://github.com/elad9219/travelad-Backend.git
cd travelad-Backend
```

Start the isolated development databases:

```bash
docker compose -f compose.local.yml up -d --wait
```

| Service | Local address |
| --- | --- |
| PostgreSQL | `127.0.0.1:15432` |
| Redis | `127.0.0.1:26379` |

Create the private application configuration:

```bash
cp src/main/resources/application.properties.example \
   src/main/resources/application.properties
```

Configure the following environment variables in your terminal or IDE run configuration:

| Variable | Purpose |
| --- | --- |
| `GOOGLE_PLACES_API_KEY` | Google Places API access |
| `GEOAPIFY_API_KEY` | Attraction discovery |
| `WEATHERAPI_API_KEY` | Current weather |

The `local` Spring profile overrides the database connection settings with the local Docker services. Do not use the public demo's database credentials for local development.

For a fresh local database, initialize the schema once:

```bash
./mvnw spring-boot:run \
  -Dspring-boot.run.profiles=local \
  -Dspring-boot.run.arguments=--spring.jpa.hibernate.ddl-auto=update
```

After initialization, stop the application and start it normally:

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

The normal local profile validates the existing schema. The temporary schema-update option is intended only for a fresh local development database.

Local API: `http://localhost:8080`

Local Swagger UI: `http://localhost:8080/swagger-ui.html`

Keep real credentials outside tracked files.

## REST API

| Method | Endpoint | Purpose |
| --- | --- | --- |
| GET | `/api/places/search` | Find destination information |
| GET | `/api/places/photo` | Retrieve an available destination photo |
| GET | `/flights` | Default simulated flight search |
| GET | `/flights/advancedFlightSearch` | Advanced simulated flight search |
| GET | `/hotels/by-city-name` | Hotel discovery |
| GET | `/hotels/offers` | Hotel offer lookup |
| GET | `/api/geoapify/places` | Discover attractions |
| GET | `/weather` | Retrieve current weather |
| GET | `/iata-codes` | Retrieve airport-code mappings |
| GET | `/cache/cities` | Read recent search history |
| POST | `/cache/cities` | Add a recent destination |
| DELETE | `/cache/cities` | Remove a recent destination |
| DELETE | `/cache/cities/clear` | Clear recent destinations |
| GET | `/api/health` | Application readiness |
| GET | `/v3/api-docs` | OpenAPI specification |

Example requests:

```bash
curl http://localhost:8080/api/health

curl 'http://localhost:8080/flights?city=Paris'

curl 'http://localhost:8080/weather?city=London'
```

See [OpenAPI documentation](https://travelad.runmydocker-app.com/swagger-ui.html) for supported query parameters and response schemas.

## Reliability and caching

- PostgreSQL stores persistent destination and attraction data.
- Redis supports browser-associated search history and shared request quota counters.
- City photo resolution prioritizes the local frontend catalog before external fallbacks.
- Attraction selection validates destination identity and deduplicates results.
- Wikimedia image matching attempts to associate images with the correct attraction.
- Weather results use short-lived caching and bounded provider requests.
- Provider failures and unavailable images are handled without requiring every dashboard panel to succeed.
- Readiness checks are separate from external provider requests.

Data from external services remains subject to provider availability, licensing, retention rules, and quotas.

## Tests

```bash
TRAVELAD_REDIS_TEST_PORT=26379 ./mvnw clean verify
```

The verified application release passed **375 automated backend tests**.

GitHub Actions builds and verifies the project with Java 21 and an isolated Redis service. Live provider and deployment checks are performed separately.

## Deployment

The public backend is hosted on RunMyDocker:

```text
https://travelad.runmydocker-app.com
```

Build the container for Linux AMD64:

```bash
docker buildx build \
  --platform linux/amd64 \
  --load \
  --tag travelad-backend:local .
```

The Dockerfile builds the application using Maven and runs it on Java 21. Private configuration files are excluded from the Docker build context.

Hosted configuration is injected through `SPRING_APPLICATION_JSON`, including provider credentials, PostgreSQL and Redis connections, and the server port.

The backend uses port `8080`. The public frontend runs on Vercel.

The demo hosting service may suspend idle containers. The frontend performs readiness checks, and a separate portfolio workflow periodically wakes the backend and verifies selected service connections.

## Demo limitations

- Flight schedules, prices, and availability are simulated.
- Hotel prices are illustrative and do not represent live booking offers.
- Attraction coverage and image availability vary by destination.
- Weather data reflects the upstream provider's latest available observation.
- The public demo uses quota-limited external services.
- No payment or booking functionality is provided.

## Attribution

City and attraction information is supplied by GeoNames, Google, Geoapify, OpenStreetMap, and WeatherAPI as applicable. Wikimedia photographs and local image catalogs retain their respective attribution and licensing information in the application.

Airline names and logos are used for illustrative identification. This demo is not affiliated with or endorsed by the displayed airlines or hotels.

## Author

Elad Tennenboim

- [GitHub](https://github.com/elad9219)
- [Portfolio](https://eladt-portfolio.vercel.app/)
- [LinkedIn](https://www.linkedin.com/in/elad-tennenboim/)
- [Email](mailto:elad9219@gmail.com)