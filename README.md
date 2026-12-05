# Ticketing & Reservation API

Organizers create and publish events, customers reserve seats. Spring Boot 4.2, Java 21, H2.

## Running

Needs JDK 21. No other setup.

```bash
./mvnw spring-boot:run
```

- API: http://localhost:8080
- Swagger UI: http://localhost:8080/swagger-ui.html
- OpenAPI spec: http://localhost:8080/v3/api-docs
- Health: http://localhost:8080/actuator/health

```bash
./mvnw verify              # tests + coverage report in target/site/jacoco/index.html
docker compose up --build  # optional
```

The database is in-memory H2, so data is gone after a restart. The schema is created by Flyway (`src/main/resources/db/migration`).

`APP_JWT_SECRET` sets the signing key for the tokens (at least 32 bytes). If it is not set, a default from `application.yml` is used so the project runs out of the box. That default is for local use only. Token lifetimes, rate limits and the idempotency TTL are in `application.yml` too.

### Seed users

Created at startup (unless the `prod` profile is active).

| Email | Password | Role |
|---|---|---|
| admin@ticketing.local | `Admin123!` | ADMIN |
| organizer1@ticketing.local | `Organizer123!` | ORGANIZER |
| organizer2@ticketing.local | `Organizer123!` | ORGANIZER |
| customer1@ticketing.local | `Customer123!` | CUSTOMER |
| customer2@ticketing.local | `Customer123!` | CUSTOMER |

Two organizers and two customers, so "organizer2 can't edit organizer1's event" can be tried by hand.

## Endpoints

| Method | Path | Who |
|---|---|---|
| POST | `/api/auth/register` | anyone |
| POST | `/api/auth/login` | anyone |
| POST | `/api/auth/refresh` | anyone with a refresh token |
| POST | `/api/events` | ORGANIZER, ADMIN |
| PUT | `/api/events/{id}` | owner, ADMIN |
| POST | `/api/events/{id}/publish` | owner, ADMIN |
| GET | `/api/events?ownerId=` | logged in |
| GET | `/api/events/{id}` | logged in |
| GET | `/api/events/public?from=&to=&q=` | anyone |
| POST | `/api/events/{id}/reservations` | CUSTOMER, ADMIN (needs `Idempotency-Key`) |
| POST | `/api/reservations/{id}/confirm` | the customer, the event owner, ADMIN |
| POST | `/api/reservations/{id}/cancel` | the customer, the event owner, ADMIN |
| GET | `/api/reservations/{id}` | the customer, the event owner, ADMIN |
| GET | `/api/audit-logs` | ADMIN |

The last two GETs and `GET /api/events/{id}` are not in the brief. I added them to be able to look at a single event or reservation and to see the audit log without opening the database.

The event lists take `page` and `size` (max 100).

Errors all look like this:

```json
{
  "timestamp": "2026-12-04T12:10:31.512Z",
  "status": 409,
  "code": "NOT_ENOUGH_SEATS",
  "message": "Not enough seats available",
  "path": "/api/events/0b6c6d0e-3a53-4f0e-9d53-6f8f6f0a2f6b/reservations"
}
```

The codes are in `ErrorCode`. 400 bad request, 401 no or invalid token, 403 not allowed, 404 not found, 409 the request is valid but doesn't fit the current state (sold out, event already started, ...), 422 idempotency key reused for a different request, 429 too many requests.

## Auth flow

1. `POST /api/auth/login` with email and password returns an access token (15 minutes) and a refresh token (7 days). Both are JWTs signed with HS256.
2. The access token goes into the `Authorization: Bearer <token>` header.
3. When it has expired, `POST /api/auth/refresh` with `{"refreshToken": "..."}` returns a new pair. The user is loaded again at this point, so the new token has the current roles.

Both tokens have a `token_type` claim (`access` or `refresh`). A refresh token is not accepted in the `Authorization` header and an access token is not accepted by the refresh endpoint.

A sample access token:

```
eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiI0N2VkMzFjMi0zZWVjLTQ0MGItOWY1ZS0yMjgxOTNkOWFjY2IiLCJyb2xlcyI6WyJDVVNUT01FUiJdLCJpc3MiOiJ0aWNrZXRpbmctYXBpIiwiZXhwIjoxNzk2MzgzMTE0LCJ0b2tlbl90eXBlIjoiYWNjZXNzIiwiaWF0IjoxNzk2MzgyMjE0LCJqdGkiOiI1YWE2OWE1OS04NjVjLTRjZGYtYWExZi04OGIyY2FiOTk2NjgiLCJlbWFpbCI6ImN1c3RvbWVyMUB0aWNrZXRpbmcubG9jYWwifQ.jUj3auRvelVDOyVmAIwxbRv6ja5Q36_Nn4ta7sY4RgE
```

Decoded payload:

```json
{
  "sub": "47ed31c2-3eec-440b-9f5e-228193d9accb",
  "roles": ["CUSTOMER"],
  "iss": "ticketing-api",
  "token_type": "access",
  "iat": 1796382214,
  "exp": 1796383114,
  "jti": "5aa69a59-865c-4cdf-aa1f-88b2cab99668",
  "email": "customer1@ticketing.local"
}
```

(It was signed with a throwaway key, so it won't be valid on your instance.)

### Trying it in Swagger UI

Open http://localhost:8080/swagger-ui.html.

To log in:

1. Run `POST /api/auth/login` with one of the seed users, for example
   ```json
   { "email": "organizer1@ticketing.local", "password": "Organizer123!" }
   ```
2. Copy the value of `accessToken` from the response, without the quotes.
3. Click **Authorize** (top right), paste the token and confirm. Don't type `Bearer` in front of it, Swagger adds that itself.

To switch to another user, click **Authorize**, then **Logout**, and paste the new token. Without the logout Swagger keeps sending the old one. Reloading the page also clears it.

The real response is under **Server response**. The **Responses** table further down only shows example values (`"title": "string"`, ids starting with `3fa85f64`), those ids don't exist.

A full run:

1. As `organizer1`, `POST /api/events`:
   ```json
   {
     "title": "Rock Concert",
     "venue": "Istanbul Arena",
     "startsAt": "2027-06-01T18:00:00Z",
     "endsAt": "2027-06-01T22:00:00Z",
     "capacity": 10
   }
   ```
   Copy the `id` from the response.
2. `POST /api/events/{id}/publish` with that id.
3. Log in as `customer1` (`Customer123!`) and authorize with the new token.
4. `POST /api/events/{id}/reservations` with the event id, any value in `Idempotency-Key` (for example `test-1`) and the body `{ "seats": 2 }`. Copy the reservation `id`.
5. `POST /api/reservations/{id}/confirm`, then `POST /api/reservations/{id}/cancel`.

Things worth trying after that:

| Do this | Expected |
|---|---|
| Send step 4 again with the same key and body | The same reservation, with the header `Idempotent-Replayed: true` |
| Same key, but `seats` changed | 422 `IDEMPOTENCY_KEY_REUSED` |
| Ask for more seats than are left (new key each time) | 409 `NOT_ENOUGH_SEATS` |
| `POST /api/events` with the customer token | 403 |
| Log out in Swagger and call `GET /api/events` | 401 |
| `GET /api/events/public` without a token | 200, the published events |
| `PUT /api/events/{id}` as `organizer2` on an event of `organizer1` | 403 |
| `GET /api/audit-logs` as `admin@ticketing.local` (`Admin123!`) | Everything that was done above |

The access token is valid for 15 minutes. If the answers turn into 401, log in again.

## Design notes

### Package layout

```
com.ticketing
├── controller   REST endpoints
├── service      business rules and transactions
├── repository   Spring Data JPA
├── entity       JPA entities
├── dto          request and response records
├── security     CurrentUser, rate limit interceptor
├── exception    ErrorCode, ApiException, GlobalExceptionHandler
└── config       security, OpenAPI, seed data
```

Controllers read the caller from the token (`CurrentUser`) and pass it to the service. The services decide what is allowed and what is not.


### Idempotency

`POST /api/events/{id}/reservations` needs an `Idempotency-Key` header (400 without it).

| Case | Response |
|---|---|
| New key | 201, reservation is created |
| Same key, same request | 201 with the first response again and `Idempotent-Replayed: true`. No second reservation. |
| Same key, different seats or different event | 422 `IDEMPOTENCY_KEY_REUSED` |
| The first request failed (sold out etc.) | Nothing is stored, the key can be used again |

How it works:

- The controller first looks the key up. If it is there, the stored response is returned.
- Otherwise `ReservationService.reserve` runs in one transaction: insert the key row, take the seats, insert the reservation, save the response on the key row. If anything fails, all of it is rolled back, including the key.
- `idempotency_keys` has a unique constraint on `(user_id, endpoint, idem_key)`. If the same key arrives twice at the same moment, the second insert fails on that constraint before any seat is taken. That request then returns the response of the first one, or 409 `IDEMPOTENCY_KEY_IN_PROGRESS` if the first one hasn't committed yet.

Notes:

- Keys are per user. Two customers can use the same key.
- The request hash is SHA-256 of event id + seats.
- The brief lists `responseHash`. I store it, but a hash can't be sent back to the client, so there is also a `response_body` column.
- The `status` column is `IN_PROGRESS` when the row is inserted and `COMPLETED` at the end of the same transaction, so other requests only ever see `COMPLETED` rows.
- Keys expire after 24 hours. An expired key is treated as new, and a scheduled job deletes old rows.
- Confirm and cancel don't need a key. Calling them twice gives the same result.

### Reservation status

`PENDING -> CONFIRMED -> CANCELLED` or `PENDING -> CANCELLED`.

PENDING and CONFIRMED both hold seats, cancelling gives them back. Confirm and cancel lock the reservation row first (`select ... for update`), so two cancel requests at the same time can't release the seats twice. Confirming a cancelled reservation is 409.

### Security

- Spring Security's resource server support does the token checking, I didn't write my own JWT filter.
- Passwords are stored as BCrypt hashes.
- Roles are checked by the URL rules in `SecurityConfig`. Ownership ("is this your event?") is checked in the services.
- Register always creates a CUSTOMER, there is no way to ask for another role.
- Somebody else's draft event answers 404 on read and reserve, 403 on update and publish.
- Rate limiting (Bucket4j, in memory): login/register/refresh 30 per minute per IP, reservations 60 per minute per user. 429 with `Retry-After`.
- 401 and 403 from the security filters are forwarded to `GlobalExceptionHandler`, so they have the same JSON body as other errors.

### Audit log

Logins (also failed ones), registrations, token refreshes, denied requests (403) and every change to an event or reservation are written to `audit_logs` with user id, IP and user agent. For events and reservations the audit row is saved in the same transaction as the change.

## Tests

`./mvnw verify` runs 64 tests in about 20 seconds, line coverage is around 95%.

- `ReservationServiceTest` - unit test with Mockito for the reservation rules.
- `AuthControllerTest`, `EventControllerTest`, `ReservationControllerTest` - the whole application on H2 through MockMvc, with real tokens from the login endpoint.
- `SecurityRulesTest` - a table of method, path, user and expected status.
- `RateLimitTest` - the 429 cases.
- `ReservationConcurrencyTest` - threads:
    - 40 requests for an event with 10 seats: exactly 10 succeed, 30 get `NOT_ENOUGH_SEATS`
    - 12 requests with the same `Idempotency-Key`: one reservation
    - 8 cancels of the same reservation: seats are released once
    - the organizer lowers the capacity while customers are reserving: never overbooked

