[![CI](https://github.com/neda-alempijevic/payment-trace-analyzer/actions/workflows/ci.yml/badge.svg)](https://github.com/neda-alempijevic/payment-trace-analyzer/actions/workflows/ci.yml)

# payment-trace-analyzer

Rebuilds one ATM transaction from four simulated component logs and names what went wrong first, citing the log lines.

> All logs in this repository are SIMULATED. This project is not affiliated with, and does not model, any real vendor's system.

From `POST /api/demo?seed=42` (132 lines parsed, 9 transactions, 4 failed):

```text
PROCESSED_AFTER_REVERSAL  INCONSISTENT  CRITICAL
ATM00421-992798-1218125850
Transaction ATM00421-992798-1218125850 is inconsistent: a retransmitted 0200 with the same STAN reached the issuer 185 ms after the reversal and was approved. Funds may be held without cash dispensed; manual check required.

LATE_RESPONSE_REVERSED  FAILED  ERROR
ATM00418-576170-1218124350
Transaction ATM00418-576170-1218124350 failed: the issuer approved after 3,600 ms, but the ATM timed out at 3,000 ms and sent a reversal (0400), which was confirmed (0410). The customer was not debited; no cash was dispensed.
```

## Why this exists

A withdrawal crosses an ATM gateway, a switch, a payment host, and an issuer. Each component writes a different format on its own clock, so the evidence for one transaction is split across four files. Engineers grep by STAN and rebuild the story by hand. This tool does that and cites the log lines.

## Quick start

Java 21. The app listens on port 8080.

```bash
./mvnw spring-boot:run
```

Windows:

```powershell
.\mvnw.cmd spring-boot:run
```

Image (multi-stage build, process runs as a non-root user):

```bash
docker build -t payment-trace-analyzer .
docker run --rm -p 8080:8080 payment-trace-analyzer
```

```bash
curl -s -X POST "http://localhost:8080/api/demo?seed=42"
curl -s -X POST "http://localhost:8080/api/demo?seed=42&noise=true"
```

`noise=true` applies the realistic noise profile with the same seed. Seed 42 with noise returns 9 transactions, 135 lines parsed, and 2 rejected.

## Demo UI

Open http://localhost:8080/. Run a seed to list each transaction, then open a row for the timeline and the log lines the diagnosis cites.

![Transaction table for a simulated seed](docs/demo-table.png)

![Timeline for one simulated transaction](docs/demo-timeline.png)

## How it works

Ingest the lines, correlate them into one trace per key, run every detector, and keep the highest-priority finding the rest of the trace does not contradict.

The key is terminal id + STAN + transmission date-time (`MMDDhhmmss`), not STAN alone. A STAN is six digits and each terminal keeps its own counter, so the same STAN is in flight on another terminal and comes around again on this one.

Parsing, correlation, and the rules are plain Java. Spring Boot serves HTTP, binds `analyzer.*`, and stores the run. Before ordering, a configured offset is subtracted per component (`analyzer.clock-offsets`). An offset that is absent is zero. Logged timestamps stay as written.

### Clock skew

Matching uses the correlation key, so events whose component clocks have been shifted still join one trace when that key agrees. The key is terminal id, STAN, and the transmission date-time field `tdt` (`MMDDhhmmss`) that every hop copies from the original request. Noise mode adds one constant shift of at most 200 ms to every log timestamp in a component file and leaves `tdt` unchanged, which is why the key survives that skew. The timeline is ordered by corrected time: the logged timestamp minus `analyzer.clock-offsets` for that component, with a missing offset treated as zero. Equal corrected times follow chain order `ATM_GATEWAY`, `SWITCH`, `PAYMENT_HOST`, `ISSUER_BANK`, then source line number; the logged timestamps on the events stay as written. The diagnosis is `UNKNOWN` with root cause `INSUFFICIENT_EVIDENCE` when the ATM gateway never logged sending the `0200`, or when no trustworthy finding remains and the trace is incomplete: a single component, or a round trip that does not show every hop's `0200`, the issuer `0210`, and the ATM's receipt of that `0210`.

## Simulated payment chain

`ATM_GATEWAY -> SWITCH -> PAYMENT_HOST -> ISSUER_BANK`. The response travels back the same way.

`ATM_GATEWAY` and `SWITCH` write key=value lines. `PAYMENT_HOST` and `ISSUER_BANK` write pipe columns `ts|comp|event|mti|tid|stan|tdt|rrn|rc|amount` (timestamp has no zone and is read as UTC):

```text
2026-12-18T12:38:50.000Z level=INFO comp=ATM_GATEWAY event=SEND mti=0200 tid=ATM00417 stan=392763 tdt=1218123850 rrn=558932262626 pan=990248******8884 amount=2000000 cur=941 to=SWITCH
2026-12-18 12:38:50.045|PAYMENT_HOST|RECV|0200|ATM00417|392763|1218123850|558932262626||2000000
```

Message types in the simulated chain are financial request/response `0200`/`0210` and reversal request/response `0400`/`0410`. Many networks use `0420`/`0430` reversal advice; the parser accepts both.

Card numbers are stored masked: first 6 digits, stars, last 4 (`990248******8884`). A full PAN on a line is rejected.

## Scenarios

Eight situations. The duplicate situation is two transactions, so a full run has 9 traces. `failedTransactions` counts `FAILED` and `INCONSISTENT` (4 on a clean seed).

| Scenario | What happens | Root cause |
| --- | --- | --- |
| `HAPPY_PATH` | Approved round trip and cash dispensed | `NONE` |
| `TIMEOUT_THEN_REVERSAL` | Issuer approves after 3,600 ms; the ATM timed out at 3,000 ms and the reversal (`0400`) was confirmed (`0410`) | `LATE_RESPONSE_REVERSED` |
| `DECLINED` | Issuer returns a business decline (`05`, `14`, `51`, or `61`) | `BUSINESS_DECLINE` |
| `MISSING_RESPONSE` | The switch sends the `0200`; the payment host never logs receiving it | `LOST_BETWEEN_HOPS` |
| `RETRY_AFTER_REVERSAL` | After a confirmed reversal, the switch resends the original `0200` and the issuer approves it | `PROCESSED_AFTER_REVERSAL` |
| `SLOW_ISSUER` | Issuer takes 2,200 ms, still inside the ATM wait; cash is dispensed | `SLOW_COMPONENT` |
| `DUPLICATE_TRANSACTION` | Two approvals, same card, amount, and terminal, 45 s apart | `SUSPECTED_DUPLICATE` on the later trace, `NONE` on the earlier |
| `ISSUER_UNAVAILABLE` | The switch returns `91` and the issuer logs nothing | `TECHNICAL_DECLINE` |

The simulation response labels both duplicate keys `SUSPECTED_DUPLICATE`. The diagnosis marks only the later approval.

## Detection rules

Root cause = what went wrong first. Lower priority number wins. Equal rank keeps the finding that was found first. The other findings stay on the transaction as support.

| Priority | Detector | Rule | Finding | Severity |
| --- | --- | --- | --- | --- |
| 1 | `ReversalRaceDetector` | A `0200` is processed on a component after a `0400` for the same key | `PROCESSED_AFTER_REVERSAL` | `CRITICAL` |
| 2 | `ReversalDetector` | A `0400` or `0420` has no matching response inside `reversal-confirm` | `REVERSAL_UNCONFIRMED` | `CRITICAL` |
| 3 | `MissingHopDetector` | A `0200` is sent and the next hop never logs receiving it | `LOST_BETWEEN_HOPS` | `ERROR` |
| 4 | `MissingHopDetector` | A hop receives a `0200` and neither forwards it nor answers | `NO_RESPONSE_FROM_COMPONENT` | `ERROR` |
| 5 | `TimeoutDetector` | The ATM stopped waiting, and a `0210` arrives after that | `LATE_RESPONSE_REVERSED` | `ERROR` |
| 6 | `TimeoutDetector` | The ATM logged `TIMEOUT`, or no `0210` arrived within `atm-timeout` | `TIMEOUT` | `ERROR` |
| 7 | `ResponseCodeDetector` | The final `0210` is `91` or `96` | `TECHNICAL_DECLINE` | `ERROR` |
| 8 | `ResponseCodeDetector` | The final `0210` is `05`, `14`, `51`, or `61` | `BUSINESS_DECLINE` | `INFO` |
| 9 | `DuplicateSuspectDetector` | Another approval, different key, same masked PAN, amount, and terminal, inside `duplicate-window`. Reported on the later trace | `SUSPECTED_DUPLICATE` | `WARNING` |
| 10 | `RetransmissionDetector` | The same component logs `0200` more than once in one direction. An identical extra copy of one line is a duplicated write. One finding lists every such component on the transaction | `RETRANSMISSION` | `INFO` |
| 11 | `SlowHopDetector` | Time on a hop, from receive to forward or to the issuer's response, exceeds `slow-hop` | `SLOW_COMPONENT` | `WARNING` |

A trace with nothing trustworthy to say, and a full route, is `NONE` (`APPROVED`). A trace too thin to judge — no ATM `0200`, a single component, or a route that was not fully observed — is `INSUFFICIENT_EVIDENCE` (`UNKNOWN`, `WARNING`). That result comes from the engine. A missing line is a gap in the evidence.

Thresholds in `src/main/resources/application.yml`:

| Property | Value |
| --- | --- |
| `analyzer.atm-timeout` | `3000ms` |
| `analyzer.slow-hop` | `1500ms` |
| `analyzer.duplicate-window` | `60s` |
| `analyzer.reversal-confirm` | `10000ms` |

## Testing under noise

Realistic noise (`NoiseOptions.realistic`) disturbs each file without changing which scenario a key was built for. A data line is dropped with probability 0.05, copied with probability 0.05, and followed by a garbage line with probability 0.02. Remaining lines are shuffled. Each component gets one clock shift of at most 200 ms, applied to every timestamp in that file. The simulated header is left in place. Garbage lines become parse errors; every other non-blank, non-comment line is an event.

`NoisyScenarioTest` runs seeds 1–50. The match rate is how often the clean root cause survived. Anything else may only be `INSUFFICIENT_EVIDENCE`. The rule is: never a different confident root cause.

| Scenario | Match rate |
| --- | --- |
| `HAPPY_PATH` | 32/50 (64%) |
| `TIMEOUT_THEN_REVERSAL` | 48/50 (96%) |
| `DECLINED` | 48/50 (96%) |
| `MISSING_RESPONSE` | 44/50 (88%) |
| `RETRY_AFTER_REVERSAL` | 47/50 (94%) |
| `SLOW_ISSUER` | 41/50 (82%) |
| `DUPLICATE_TRANSACTION` | 86/100 (86%) |
| `ISSUER_UNAVAILABLE` | 50/50 (100%) |

The duplicate scenario has two traces per seed, so its denominator is 100. Happy-path misses are complete approvals that lost a line and fell back to `INSUFFICIENT_EVIDENCE`.

Noise testing found a bug: a dropped forward line made a reversal look unconfirmed. The hop had received the request and the send line was gone, so there was no `0410`. `REVERSAL_UNCONFIRMED` outranks a lost hop, and a missing line became a confident, wrong cause. An unconfirmed reversal is now kept only when the reversal reached the issuer or the purchase itself was answered. A hop that received an `0200` and never logged sending it on is not treated as an ATM timeout. The allowed miss is `INSUFFICIENT_EVIDENCE`.

## API

Errors are [RFC 7807](https://datatracker.ietf.org/doc/html/rfc7807) `ProblemDetail` (`Content-Type: application/problem+json`).

Five endpoints. Replace the ids from the previous response. `GET /api/analyses/{id}` accepts `outcome` (`APPROVED`, `DECLINED`, `FAILED`, `INCONSISTENT`, `UNKNOWN`) and `severity` (`INFO`, `WARNING`, `ERROR`, `CRITICAL`). Those filters shorten the list; `totalTransactions` stays the count for the whole run.

```bash
curl -s -X POST "http://localhost:8080/api/demo?seed=42"
```

```bash
curl -s -X POST http://localhost:8080/api/simulations \
  -H "Content-Type: application/json" \
  -d "{\"seed\":42}"
```

Optional `scenarios` is a list of scenario names. An empty list means all eight. The response is `simulationId`, the four file names, and `expectedRootCauseByKey`.

```bash
curl -s -X POST http://localhost:8080/api/analyses \
  -H "Content-Type: application/json" \
  -d "{\"simulationId\":\"SIMULATION_ID\"}"
```

The same path accepts 1 to 4 `.log` files (multipart part `files`). `samples/` is seed 42:

```bash
curl -s -X POST http://localhost:8080/api/analyses \
  -F "files=@samples/ATM_GATEWAY.log" \
  -F "files=@samples/SWITCH.log" \
  -F "files=@samples/PAYMENT_HOST.log" \
  -F "files=@samples/ISSUER_BANK.log"
```

```bash
curl -s "http://localhost:8080/api/analyses/RUN_ID"
```

```bash
curl -s "http://localhost:8080/api/analyses/RUN_ID/transactions/ATM00421-992798-1218125850"
```

The transaction document includes `totalLatencyMs`, the timeline (`file`, `lineNumber`, fields), hop latencies, and findings. Each finding's evidence points at a file and a line.

A body without `seed`:

```bash
curl -s -X POST http://localhost:8080/api/simulations \
  -H "Content-Type: application/json" \
  -d "{}"
```

```json
{"type":"about:blank","title":"Bad request","status":400,"detail":"seed is required","instance":"/api/simulations"}
```

An unknown simulation or run is `404` with `"title": "Not found"`.

## Related tools

ELK and Splunk search at scale. You write the queries and you interpret them. OpenTelemetry and Jaeger need instrumented services; legacy and partner systems usually are not. Datadog and Dynatrace are APM and alerting.

Not a competitor: a small domain-aware layer that knows what a late `0210` after a `0400` means. Hypothetically the rules could run on events pulled from an existing log platform; only the input adapter would change.

## Design decisions

- Rules, not ML. The same logs always produce the same root cause, and every claim is backed by a log line.
- The core has no framework. Spring sits at the HTTP, configuration, and persistence edges.
- H2 stores results only. The default URL is `jdbc:h2:mem:paymenttrace`, so a restart drops them. The `file` profile (`application-file.yml`) writes `./data/paytrace`. The logs themselves are not the database.
- `details_json` holds the timeline, hop latencies, and findings in one document. Outcome, root cause, severity, and the diagnosis sentence stay columns, so a run can be filtered without opening the document. The trade-off is that SQL cannot ask about a single evidence line, and the document shape has no migration.
- Masked PAN only: first 6 and last 4. A full card number is rejected at parse time and never stored.

## Testing

```bash
./mvnw -B verify
```

Windows:

```powershell
.\mvnw.cmd -B verify
```

That is the CI command. Unit tests run with Surefire (`*Test`) and integration tests with Failsafe (`*IT`). The last local run reported **149** tests, 0 failures (145 Surefire, 4 Failsafe). Wiring Failsafe exposed two real bugs: error handler ordering, and a PAN scan false positive on correlation keys. The response scan now ignores UUIDs and correlation keys.

`ScenarioGoldenTest` checks all eight scenarios for seed 42 and for seeds 1 through 20, including the fixed diagnosis sentences (3,600 ms late approval, 185 ms retransmit, 2,200 ms on the issuer). On the inconsistent retry, supporting findings only state the late response, the retransmission, and the slow issuer; they do not claim whether the customer was debited. The earlier duplicate trace is `NONE`; the later one is `SUSPECTED_DUPLICATE`.

`NoisyScenarioTest` prints the match-rate table above and fails if any seed produces a confident root cause other than the clean one or `INSUFFICIENT_EVIDENCE`.

## Limitations and next steps

- Rules are validated only on self-generated data. This is the biggest limit. Noise mode mitigates it. Real logs would be the next test.
- No authentication on the API. Next: Spring Security, TLS, and an audit log. Transaction logs are sensitive even with masked PANs.
- Text logs only, not binary ISO 8583 (bitmap, field encoding).
- Simplified response codes. Meanings vary by network.
- Batch only, no streaming.
- Clock offsets are fixed configuration, not estimated from the logs. Noise mode's per-component shifts are not written into `analyzer.clock-offsets`; analysis uses the configured map, which is empty by default.
- Corrected times are used only to order the timeline. Detectors, hop latencies, and the trace duration still read the logged timestamps.
- Next: rules in config, `0420` advice in the generator plus repeats (`0401`/`0421`), Flyway, and ingest from a log platform.

## License

[MIT](LICENSE).
