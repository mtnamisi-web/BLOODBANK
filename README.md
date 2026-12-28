# BloodBank - Live Blood Stock, Donation & Multi-Facility Coordination

A Spring Boot platform connecting donors, local blood drive clinics, hospitals and blood bank administrators in real time.

## Problem statement

Blood donation coordination is fragmented. Donors, hospitals and administrators rely on phone calls and manual registers, so available stock is unclear, urgent requests move slowly and no one can see live drive activity. BloodBank brings live stock, emergency alerts, screening/quarantine control, QR check-in, SMS donor mobilization and multi-facility coordination into one platform.

## Live links

- **Main app:** https://bloodbank-pme5.vercel.app
- **Live command board (TV/projector):** https://bloodbank-pme5.vercel.app/board.html
- **Backend API:** https://97dee25b8d4c7437-129-222-187-106.serveousercontent.com
- **Source:** https://github.com/mtnamisi-web/BLOODBANK

> The backend link above is a temporary HTTPS tunnel to the running Spring Boot server backed by PostgreSQL. The local helper script in `bloodbank-watchdog.ps1` / `keepalive.ps1` updates `vercel.json` automatically when the tunnel rotates. Local access: http://localhost:8080

## Real-time features

- **Live WebSocket rooms + SSE fallback + polling backstop** - `/api/public/config` discovers the backend transport; `/ws` delivers facility-scoped events; `/api/public/stream` (SSE) keeps updates flowing where WebSocket upgrades are blocked.
- **Audible emergency alarms** - Critical requests, low/out-of-stock groups, expiry watch and reactive screening results trigger on-screen and Web Audio alarms (with a mute toggle).
- **Live public & staff command board** (`/board.html`) - Big-screen stock levels, urgent requests, live drive counters and SMS campaign progress.
- **Quarantine & bag state machine** - New bags start in `Quarantine`; a negative TTI screening step is required before release to `Available`; `@Version` optimistic locking prevents conflicting updates by two staff members.
- **QR donor passes & camera check-in** - Every appointment gets a printable QR pass; staff can scan with `BarcodeDetector` or type `BB...`, `APPT:id`, `DONOR:id` to check in, screen, defer or complete donations.
- **Live drive dashboard** - Registered / checked-in / screened / completed / deferred counters and units collected update instantly for every connected screen.
- **SMS donor mobilization** - Critical requests automatically match eligible compatible donors and send alerts (Africa's Talking when configured, clearly labelled `SIMULATED` otherwise) with live campaign counters. Never sells blood or pays donors.
- **Multi-facility support** - Seed facilities include Kabarak University Hospital, KNBTS Nakuru Regional Blood Transfusion Centre, Kabarak University Campus Blood Drive and Nakuru County Health Blood Hub; a header switcher scopes stock, alerts and boards per facility.
- **Audit trail** - Every status transition, screening result, request update, password reset and alert broadcast is recorded and streamed to staff screens.

## Roles

| Role | Main actions |
|---|---|
| Donor | View live stock and drives, book appointments, get a QR pass, check 56-day eligibility |
| Hospital / Doctor | Submit blood requests, see mobilization progress, track request status |
| Admin | Manage quarantine/screening, inventory states, requests, drives, facilities, check-in desk, SMS mobilization, live alerts and audit log |

## Technology stack

- Java 17+, Spring Boot 4.2.1, Maven, Lombok
- Spring Web, Spring Data JPA / Hibernate, Spring Security, JWT (JJWT), BCrypt
- PostgreSQL 15
- WebSocket, Server-Sent Events, Web Audio API, QR generator, BarcodeDetector
- Static HTML/CSS/JavaScript frontend on Vercel, source on GitHub

## Run locally

```bash
cd bloodbank
mvn spring-boot:run
```

Then open http://localhost:8080

## Configuration

Environment variables with local defaults:

| Variable | Purpose |
|---|---|
| `DATABASE_URL` | JDBC PostgreSQL connection URL |
| `DB_USERNAME` / `DB_PASSWORD` | Database credentials |
| `JWT_SECRET` | Signing secret; if unset or short, a random 64-char secret is generated and persisted in `~/.bloodbank/jwt-secret.key` |
| `PASSWORD_RESET_WORD` | Demo password reset word (default `happy`; change for production) |
| `CORS_ALLOWED_ORIGINS` | Comma-separated allowed origins |
| `PUBLIC_BACKEND_URL` | Override backend origin advertised by `/api/public/config` |
| `AT_API_KEY` / `AT_USERNAME` / `AT_SENDER` | Africa's Talking SMS credentials (optional; without them SMS is simulated) |
| `SMS_MAX_RECIPIENTS` | Per-campaign cap (default 50) |
| `PORT` | Server port (default `8080`) |

## Deployment

`render.yaml` describes a permanent Render + Neon PostgreSQL deployment. Set the environment variables above (including a long random `JWT_SECRET` and a non-default `PASSWORD_RESET_WORD`) when deploying permanently.

## Business model

Revenue comes from SaaS subscriptions, onboarding, blood-drive packages, SMS mobilization and county/hospital contracts - never from selling blood or paying donors.
