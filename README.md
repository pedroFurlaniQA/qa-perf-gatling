# qa-perf-gatling · How to structure a Gatling project

[![ci](../../actions/workflows/ci.yml/badge.svg)](../../actions/workflows/ci.yml)
![gatling](https://img.shields.io/badge/gatling-3.16.1-FF9916)
![scala](https://img.shields.io/badge/scala-2.13-DC322F)
![java](https://img.shields.io/badge/java-17%2B%20%C2%B7%20tested%2021%20%26%2025-orange)
![tests](https://img.shields.io/badge/tests-24%20scalatest%20%2B%20gatling-green)

A proof of concept of **what a well-built performance test project looks like** with
Gatling 3.16 and Scala. It is not a quick script. It shows a structure that holds up when the
suite grows, the team changes and the tests run in CI:

- **Layers with one job each.** Endpoints → scenarios → simulations, plus test data in feeders.
- **No hardcoded numbers.** Every setting comes from `-D` flags or environment variables, and is validated.
- **Four load profiles from one simulation.** Smoke, load, stress and spike, picked with one flag.
- **SLOs that break the build.** Global p95 and error rate, plus a stricter per-request rule for checkout.
- **The framework is tested too.** Unit tests for its logic, and integration tests that run the
  real simulations against a local stub of the API. Those include **negative tests** that prove a
  broken API turns the build red.
- **Runs the same everywhere:** laptop, Docker, Jenkins and GitHub Actions.

Each design choice below links to its source: the official Gatling documentation, or the literature behind it.

> The target is `https://api-ecomm.gatling.io`, the public demo API that Gatling provides for
> practice. Its login (`admin` / `gatling`) is the public demo account. The defaults are tiny
> (1 user). Keep the load small, and point `BASE_URL` at your own environment for real tests.

```mermaid
flowchart LR
    subgraph config["Configuration"]
        F["-D flags / env vars"] --> C["TestConfig<br/>validated"]
    end
    subgraph code["src/test/scala/perf"]
        E["endpoints<br/>one request + checks"] --> S["scenarios<br/>user journeys"]
        D["feeders<br/>data/*.csv"] --> S
        S --> SIM["simulations<br/>what to run"]
        B["BaseSimulation<br/>protocol · profile · SLOs"] --> SIM
    end
    C --> B
    SIM -->|"./mvnw gatling:test"| API[(API under test)]
    SIM --> R["HTML report<br/>target/gatling"]
    SIM --> G{"assertions"}
    G -->|pass| OK[exit 0]
    G -->|fail| KO[red build]
```

## Contents

- [Quickstart](#quickstart)
- [Why this structure](#why-this-structure)
- [Write your first test](#write-your-first-test)
- [Configuration](#configuration)
- [Load profiles](#load-profiles)
- [Pass/fail criteria](#passfail-criteria)
- [How the framework itself is tested](#how-the-framework-itself-is-tested)
- [Repository layout](#repository-layout)
- [Reading the report](#reading-the-report)
- [Run in Docker, Jenkins and GitHub Actions](#run-in-docker-jenkins-and-github-actions)
- [Versions](#versions)
- [Troubleshooting](#troubleshooting)
- [Status](#status)
- [Roadmap](#roadmap)
- [References](#references)

## Quickstart

Requires **JDK 17+** (`java -version`). You don't install Maven, Scala or Gatling: the Maven
Wrapper downloads Maven, and Maven downloads the rest.

```powershell
# 1. Unit + integration tests: offline, about 30 s
.\mvnw.cmd test

# 2. Smoke test against the demo API: 1 user, every read endpoint once
.\mvnw.cmd gatling:test

# 3. The full e-commerce journey (browse + login + cart + checkout) under a small load
.\mvnw.cmd gatling:test "-Dgatling.simulationClass=perf.simulations.EcommerceSimulation" "-Dprofile=load" "-Drate=1" "-DdurationSeconds=30"
```

On Linux, macOS and in CI, use `./mvnw` and leave out the quotes.

> **PowerShell:** wrap every `-D...` argument in quotes. Without them, PowerShell splits
> `-Dgatling.simulationClass=perf.simulations.X` at the first dot and Maven fails with
> `Unknown lifecycle phase ".simulationClass=..."`.

The end of a run:

```
[EcommerceSimulation] profile=load baseUrl=https://api-ecomm.gatling.io users=1 rate=1.0/s ramp=10s duration=30s ...
> Login                  |        35 |        35 |         0
> Add to cart            |        35 |        35 |         0
> Checkout               |        35 |        35 |         0
> request count          |       315 |       315 |         -
Global: percentage of failed events is less than or equal to 1.0 : true (actual : 0.0)
Global: 95th percentile of response time is less than 3000.0 : false (actual : 3717.0)
Checkout: count of failed events is 0.0 : true (actual : 0.0)
Reports generated, please open the following file: target/gatling/ecommercesimulation-<timestamp>/index.html
```

This run had zero errors, but the shared demo API was slow at that moment, so the p95 SLO failed
and Maven ended with `BUILD FAILURE`. That is the intended behaviour: a slow system fails the run,
even when every request succeeds.

## Why this structure

| Principle | How it is applied here | Source |
|---|---|---|
| A simulation says **what** runs; scenarios say **what a user does**; requests say **how to call an endpoint** | `simulations/` → `scenarios/` → `endpoints/`. Each request is defined once and reused by every journey | Gatling: [Simulation](https://docs.gatling.io/concepts/simulation/), [Scenario](https://docs.gatling.io/concepts/scenario/), [HTTP request](https://docs.gatling.io/reference/script/http/request/) |
| **Nothing hardcoded** that changes between runs or environments | `TestConfig` reads `-D` flags, then env vars, then defaults, and validates the values before the run | Gatling: [Passing parameters](https://docs.gatling.io/guides/optimize-scripts/passing-parameters/) |
| **Open workload model** for systems whose users arrive on their own (web, public APIs) | All four profiles inject users per second (`rampUsersPerSec`, `constantUsersPerSec`...). A slow system shows up as growing latency instead of slowing the test down | Gatling: [Injection](https://docs.gatling.io/concepts/injection/) · Schroeder et al., [*Open Versus Closed: A Cautionary Tale*](https://www.usenix.org/conference/nsdi-06/open-versus-closed-cautionary-tale), NSDI 2006 |
| **Check the content**, not only the status code | Each request checks the status **and** a body field, e.g. `jsonPath("$.id").is("#{productId}")`. Values needed later are saved with `saveAs` | Gatling: [Checks](https://docs.gatling.io/concepts/checks/) |
| **Test data comes from feeders** | CSV files + `Feeders` (`random` for the traffic mix, `circular` for accounts). Data files are validated by unit tests | Gatling: [Feeders](https://docs.gatling.io/concepts/session/feeders/) |
| **Pass/fail is automatic** and based on **percentiles**, not averages | Global p95 + error %, and a per-request rule for checkout. A failed assertion fails the build | Gatling: [Assertions](https://docs.gatling.io/concepts/assertions/) · Google SRE book, [Service Level Objectives](https://sre.google/sre-book/service-level-objectives/) |
| **Reproducible build** | Maven Wrapper pins Maven 3.9.16; every plugin version is pinned in `pom.xml`; Dependabot proposes updates | [Maven Wrapper](https://maven.apache.org/tools/wrapper/) · Gatling: [Maven plugin](https://docs.gatling.io/integrations/build-tools/maven-plugin/) |
| **Test code is code**: it gets tests | ScalaTest unit tests, plus integration tests that run the simulations against a stub, with negative cases | [ScalaTest Maven plugin](https://www.scalatest.org/user_guide/using_the_scalatest_maven_plugin) |
| **Configuration only where it differs from the default** | No `gatling.conf`: Gatling's defaults are used as they are | Gatling: [Configuration](https://docs.gatling.io/concepts/configuration/) |

## Write your first test

The finished version of this section is
[`ExampleSimulation.scala`](src/test/scala/perf/simulations/ExampleSimulation.scala). The goal is to
load-test **product search**: `GET /products?search=<term>`.

### 1. Try the endpoint by hand

```powershell
curl.exe "https://api-ecomm.gatling.io/products?search=bag"
```
```json
{"products":[{"id":0,"name":"Pink Throwback Hip Bag","price":32, ...}],"totalPages":1}
```

Write down three things: the **status** (200), a **field that proves it worked** (`products[*].id`),
and **what varies** between users (the search term).

### 2. Put the data that varies in a CSV

[`src/test/resources/data/search-terms.csv`](src/test/resources/data/search-terms.csv). The first
line is the column name, and the column name becomes a session variable:

```csv
searchTerm
bag
bottle
satchel
```

### 3. Write the simulation

Create `src/test/scala/perf/simulations/ExampleSimulation.scala`. Extending `BaseSimulation`
gives you the base URL, the load profile and the SLOs:

```scala
package perf.simulations

import io.gatling.core.Predef._
import io.gatling.http.Predef._
import perf.core.BaseSimulation

class ExampleSimulation extends BaseSimulation {

  // data: each virtual user takes a random line of the CSV
  private val terms = csv("data/search-terms.csv").random

  // request: a name (one line in the report), the call, and the checks
  private val searchProducts =
    http("Search products")
      .get("/products")
      .queryParam("search", "#{searchTerm}")             // value from the CSV column
      .check(status.is(200))                              // the call worked
      .check(jsonPath("$.products[*].id").count.gt(0))    // and returned something

  // scenario: what ONE virtual user does, in order
  private val searchScenario =
    scenario("Search")
      .feed(terms)
      .exec(searchProducts)
      .pause(1)                                           // think time

  // run: injects the profile chosen with -Dprofile and applies the SLOs
  run(searchScenario)
}
```

### 4. Run it

```powershell
.\mvnw.cmd gatling:test "-Dgatling.simulationClass=perf.simulations.ExampleSimulation"
.\mvnw.cmd gatling:test "-Dgatling.simulationClass=perf.simulations.ExampleSimulation" "-Dprofile=load" "-Drate=2" "-DdurationSeconds=30"
```

### 5. Make it fail on purpose, once

A check that never fails proves nothing. Change `status.is(200)` to `status.is(201)` and run it again:
the request shows as `KO` and the run ends with `BUILD FAILURE`. Change it back afterwards.
The integration tests do the same thing automatically ([below](#how-the-framework-itself-is-tested)).

### 6. Promote pieces to the shared layers when a second test needs them

`ExampleSimulation` keeps everything in one file so you can read it top to bottom. As the suite
grows, each piece moves to its own layer:

| When... | Move it to | Example already in the repo |
|---|---|---|
| another test calls the same endpoint | `perf/endpoints/Endpoints.scala` | `ProductApi.search` |
| another test uses the same data | `perf/feeders/Feeders.scala` | `Feeders.searchTerms` |
| the journey has more than one step | `perf/scenarios/Scenarios.scala` | `Scenarios.browse` |
| an endpoint needs its own SLO | `override def assertions` in the simulation | `EcommerceSimulation` (checkout) |

After the move, a simulation is only the decision of what to run.
See [`Simulations.scala`](src/test/scala/perf/simulations/Simulations.scala):

```scala
class EcommerceSimulation extends BaseSimulation {
  override protected def assertions: Seq[Assertion] =
    super.assertions :+ details("Checkout").failedRequests.count.is(0L)

  run(Scenarios.browse, Scenarios.purchase)
}
```

### Cheat sheet

| I want to... | Code |
|---|---|
| send a JSON body built from session values | `.body(ElFileBody("bodies/cart.json")).asJson` with `#{var}` inside the file |
| send a form | `.formParam("username", "#{username}")` |
| send a header | `.header("Authorization", "#{accessToken}")` |
| save a value for the next request | `.check(jsonPath("$.sessionId").saveAs("sessionId"))` |
| compare with a session value | `.check(jsonPath("$.id").is("#{productId}"))` |
| repeat steps | `.repeat(3) { exec(ProductApi.byId) }` |
| random think time | `.pause(config.pauseMin, config.pauseMax)` |
| send only some users through a step | `.randomSwitch(20.0 -> exec(CartApi.checkout))` |
| print a value while debugging | `.exec { s => println(s("sessionId").as[String]); s }` |
| log every failing request | uncomment the logger in `src/test/resources/logback-test.xml` |

## Configuration

Every value is read from, in this order: a **JVM system property** (`-Dusers=10`), then an
**environment variable** (`USERS=10`), then the default. If a value can't be used (`-Dusers=ten`,
an unknown profile, `pauseMin > pauseMax`...), the run stops **before the first request** with a
message that names the key: `Invalid value for 'users': 'ten'`.

| Property (`-D`) | Env var | Default | Meaning |
|---|---|---|---|
| `gatling.simulationClass` | (Maven only) | `perf.simulations.SmokeSimulation` | Simulation to run |
| `baseUrl` | `BASE_URL` | `https://api-ecomm.gatling.io` | API under test |
| `profile` | `PROFILE` | `smoke` | `smoke`, `load`, `stress` or `spike` |
| `users` | `USERS` | `1` | smoke: users at once · spike: users in the burst |
| `rate` | `RATE` | `2` | load / stress / spike: new users per second |
| `rampSeconds` | `RAMP_SECONDS` | `10` | ramp-up time |
| `durationSeconds` | `DURATION_SECONDS` | `30` | time at the target rate |
| `pauseMinMs` / `pauseMaxMs` | `PAUSE_MIN_MS` / `PAUSE_MAX_MS` | `500` / `1500` | random think time between steps |
| `p95Ms` | `P95_MS` | `3000` | **fails the run** if the global p95 is above this |
| `maxErrorPercent` | `MAX_ERROR_PERCENT` | `1` | **fails the run** if more than this % of requests fail |

Gatling itself is configured through `gatling.conf`, and this project has none because the defaults
fit. To change a Gatling setting, add `src/test/resources/gatling.conf` with only that key. One
example is `gatling.data.enableAnalytics = false`, which turns off Gatling's anonymous usage
analytics ([configuration reference](https://docs.gatling.io/concepts/configuration/)).

## Load profiles

The profile sets the **shape** of the load. One simulation covers four kinds of test, with nothing
copy-pasted. The profiles are in [`LoadProfile.scala`](src/test/scala/perf/config/LoadProfile.scala),
built with the [injection DSL](https://docs.gatling.io/concepts/injection/).

| Profile | Shape (Gatling DSL) | Question it answers | Uses |
|---|---|---|---|
| `smoke` | `atOnceUsers(users)` | Does it work at all? (every push) | `users` |
| `load` | `rampUsersPerSec(0).to(rate)` then `constantUsersPerSec(rate)` | Does it hold the expected traffic? | `rate`, `rampSeconds`, `durationSeconds` |
| `stress` | `incrementUsersPerSec(rate).times(4)`: steps of rate, 2×, 3×, 4× | Where does it start to break? | `rate`, `rampSeconds`, `durationSeconds` |
| `spike` | steady `rate`, then `stressPeakUsers(users)` in 10 s, then steady again | Does it survive a burst, and recover? | `rate`, `users`, `rampSeconds`, `durationSeconds` |

Not included on purpose:
- **Soak** is `load` with a long `durationSeconds`, so it needs no profile of its own.
- **Closed models** (`constantConcurrentUsers`) fit systems with a fixed pool of users, such as a call
  center. Add one as a fifth `LoadProfile` if your system works that way.

## Pass/fail criteria

| Level | Assertion | Where |
|---|---|---|
| Global | `failedRequests.percent.lte(maxErrorPercent)` | `BaseSimulation`, every simulation |
| Global | `responseTime.percentile(95).lt(p95Ms)` | `BaseSimulation`, every simulation |
| Per request | `details("Checkout").failedRequests.count.is(0)` | `EcommerceSimulation` |

The per-request rule is there because averages and global numbers hide the requests that matter
most. With `MAX_ERROR_PERCENT=50`, a run where every checkout fails still passes the global rule,
but it fails on the checkout rule. An integration test proves this
([below](#how-the-framework-itself-is-tested)).

The defaults are loose on purpose, because the demo API is far away and shared. For your own
service, set `P95_MS` and `MAX_ERROR_PERCENT` to the SLO agreed with the team.

## How the framework itself is tested

`./mvnw test` runs **24 tests in about 30 seconds, with no internet**. A load test that passes when
the API is broken is worse than no test, so the suite also checks that the framework **fails** when it should.

| Suite | Level | What it proves |
|---|---|---|
| [`TestConfigSpec`](src/test/scala/perf/unit/TestConfigSpec.scala) (8) | Unit | Defaults, overrides, the env var names, blank values, invalid values and impossible combinations, all rejected with clear messages |
| [`LoadProfileSpec`](src/test/scala/perf/unit/LoadProfileSpec.scala) (5) | Unit | Each profile builds the expected Gatling injection steps |
| [`TestDataSpec`](src/test/scala/perf/unit/TestDataSpec.scala) (4) | Unit | CSV headers and formats; the body template uses only variables that the scenario saves |
| [`SimulationsAgainstStubSpec`](src/test/scala/perf/integration/SimulationsAgainstStubSpec.scala) (7) | Integration | The real simulations, run by Gatling's own entry point, against [`StubApi`](src/test/scala/perf/integration/StubApi.scala) on localhost |

The integration tests:

| Test | Stub behaviour | Expected |
|---|---|---|
| Smoke, Example and Ecommerce pass | healthy | exit code **0**, and the stub received the right calls: search terms from the CSV, a session id in the cart, the token on checkout |
| Wrong body | `GET /products/{id}` returns 200 with another id | exit code **2** (assertions failed); `Get product` is KO |
| Slow API | 400 ms per response, `p95Ms=250` | exit code **2**; the p95 assertion is `false` |
| Failed checkout | `/checkout` returns 500, `maxErrorPercent=50` | exit code **2**; the global rule passes but the **checkout rule** fails |
| The stub is strict | wrong login, empty cart, no token | 401 / 400 / 401: the same rules as the real API, so the tests above can't pass because the stub accepts anything |

**A false positive these tests caught:** in the first version, the negative tests passed even though
nothing was really being checked. Gatling was crashing at startup (it needs
`--add-opens=java.base/java.lang=ALL-UNNAMED`, a JVM flag that the Maven plugin adds for you), and
"crashed" also counts as "not 0". The tests now expect the exact code **2** (assertions failed) and
look for the specific assertion in the log, so a crash can't pass as a detected failure.

The pyramid, from cheap to expensive:

```
            ▲   on demand: load / stress / spike against a real environment (Jenkins, Actions)
           ▲▲▲  every push: SmokeSimulation against the demo API (CI)
         ▲▲▲▲▲  every build: 7 integration tests, simulations vs local stub (offline)
       ▲▲▲▲▲▲▲  every build: 17 unit tests + compilation of every simulation
```

## Repository layout

| Path | What |
|---|---|
| `src/test/scala/perf/config/` | `TestConfig` (reads and validates every setting) and `LoadProfile` (the four shapes) |
| `src/test/scala/perf/core/BaseSimulation.scala` | What every simulation shares: protocol, profile, SLOs |
| `src/test/scala/perf/endpoints/` | One request per endpoint, with its checks: `SessionApi`, `AuthApi`, `ProductApi`, `CartApi` |
| `src/test/scala/perf/feeders/` | Test data: which CSV, and in which order (`random` / `circular`) |
| `src/test/scala/perf/scenarios/` | User journeys: `smoke`, `browse`, `purchase` |
| `src/test/scala/perf/simulations/` | What to run: `SmokeSimulation`, `EcommerceSimulation`, **`ExampleSimulation`** |
| `src/test/scala/perf/unit/` | Unit tests for config, profiles and data |
| `src/test/scala/perf/integration/` | `StubApi` (JDK HTTP server, no extra dependency) and the simulation tests |
| `src/test/resources/data/` · `bodies/` | CSV files, and JSON body templates with `#{var}` placeholders |
| `src/test/resources/logback-test.xml` | Log level (switch on request logging for debugging) |
| `pom.xml` · `mvnw` · `.mvn/` | Build: every version pinned in one place, Maven Wrapper |
| `Dockerfile` | Image with the JDK, the dependencies and the compiled tests |
| `Jenkinsfile` | Parameterized pipeline: tests → load test → archived report |
| `.github/workflows/ci.yml` | GitHub Actions: tests (JDK 21 + 25) → smoke → quality gate, plus manual runs |
| `.github/dependabot.yml` | Weekly PRs for Gatling, plugins, Actions and the Docker image |
| `site/index.html` · `wrangler.jsonc` | One-page visual explanation of the project. Publish it with `npx wrangler deploy` (Cloudflare) or any static host |

## Reading the report

The report is at `target/gatling/<simulation>-<timestamp>/index.html`. In CI it is the
`gatling-report` artifact. Reference: [Gatling HTML reports](https://docs.gatling.io/reference/stats/reports/oss/).

| Look at | Why |
|---|---|
| **Assertions** (top) | The verdict: which SLO passed or failed |
| **Response time percentiles** p95 / p99 | What the slowest 5% / 1% of users get. The mean hides them |
| **KO** count and the **Errors** table | Which request failed, and the exact check that broke |
| **Active users / Requests per second** over time | Whether throughput followed the load or flattened (saturation) |
| **Response time over time** | Response time going up while the load stays flat points to a leak or a growing queue |
| One tab per request | Find the slow endpoint before blaming "the API" |

A short write-up template for a run:

```
Run:         EcommerceSimulation · profile=load · rate=5/s · 5 min · <env> · <commit>
Verdict:     PASS / FAIL (which assertion)
Throughput:  <rps> rps sustained, <n> requests, <x>% KO
Latency:     p95 <ms> · p99 <ms> · slowest request: <name>
Finding:     what changed since the last run, and the evidence (report, graph)
Next step:   ticket / tuning / re-run with <profile>
```

## Run in Docker, Jenkins and GitHub Actions

### Docker

The image contains the JDK, the dependencies and the compiled tests. Settings go in as `-e` env vars.

```powershell
docker build -t qa-perf-gatling .
docker run --rm -v "${PWD}/target:/app/target" qa-perf-gatling
docker run --rm -e PROFILE=load -e RATE=5 -v "${PWD}/target:/app/target" qa-perf-gatling "-Dgatling.simulationClass=perf.simulations.EcommerceSimulation"
```

The `-v` mount puts the HTML report in your local `target/gatling`. The same image runs on any
container runner: Jenkins agents, Kubernetes jobs, AWS ECS/Fargate.

### Jenkins

1. Create a **New Item → Pipeline**. Under *Pipeline script from SCM*, choose Git with this
   repository's URL, and set the script path to `Jenkinsfile`.
2. Build once. Jenkins reads the parameters from the `Jenkinsfile`, and the button becomes **Build with Parameters**.
3. Pick `SIMULATION`, `PROFILE`, `RATE`... and run.

The parameters become environment variables that the simulations read. They are never pasted into
a shell command. The test results go to the build's **Test Result** page, and the Gatling report is
archived with the build. With the [Gatling Jenkins plugin](https://plugins.jenkins.io/gatling/)
installed, uncomment `gatlingArchive()` to get trend charts across builds. The agent needs JDK 17+,
or you can uncomment the `docker` agent line.

### GitHub Actions

[`ci.yml`](.github/workflows/ci.yml) runs on every push and pull request:

```
tests (JDK 21, 25: unit + integration) ──► smoke (Gatling vs demo API) ──► quality-gate (summary + verdict)
```

The CI smoke uses `P95_MS=10000`. The demo API is shared and far from the runners, and its latency
was measured between 0.7 s and 4 s, so in CI the smoke checks that nothing fails, not latency.
For a heavier run, go to **Actions → ci → Run workflow** and pick the simulation, profile, rate,
duration and p95. The HTML report is the `gatling-report` artifact.

## Versions

Checked against Maven Central and GitHub on 2026-12-04. Dependabot keeps them current.

| Component | Version | Note |
|---|---|---|
| Gatling (`gatling-charts-highcharts`) | 3.16.1 | latest release ([release notes](https://docs.gatling.io/release-notes/gatling/)) |
| `gatling-maven-plugin` | 4.22.4 | latest |
| Scala | 2.13.18 | the version Gatling 3.16.1 is built with; the Scala DSL is Scala 2.13 |
| `scala-maven-plugin` | 4.10.1 | latest |
| ScalaTest · `scalatest-maven-plugin` | 3.2.20 · 2.2.0 | latest stable |
| Maven (wrapper) | 3.9.16 (wrapper 3.3.4, script-only) | latest 3.9.x, no binary jar in the repo |
| `maven-compiler-plugin` · `resources` · `jar` · `surefire` | 3.16.0 · 3.5.0 · 3.5.1 · 3.6.1 | latest stable (not the 4.0 betas) |
| JDK | release 17 · CI on 21 and 25 · Docker `eclipse-temurin:25-jdk` | LTS versions |
| GitHub Actions | `checkout@v7`, `setup-java@v6`, `upload-artifact@v7` | latest majors |

## Troubleshooting

| Symptom | Cause / fix |
|---|---|
| `Unknown lifecycle phase ".simulationClass=..."` | PowerShell split the argument at the dot: put the whole `-D...` in quotes |
| `ClassNotFoundException: perf.simulations.X` | Typo in `-Dgatling.simulationClass`: use the full name, package included |
| `Invalid value for 'users': 'ten'` | Exactly what it says: fix the flag or env var |
| `jsonPath(...).find.exists, found nothing` | The response is not what you expected. Enable the logger in `logback-test.xml` and look at the body |
| `95th percentile ... : false` on the demo API | The demo is shared and far away. Raise `-Dp95Ms`, or test your own environment |
| Integration test fails | Read `target/gatling-it/<test>.log`: it is the full Gatling console output of that run |
| `JAVA_HOME is not set` / `release 17 not supported` | Install JDK 17+ and point `JAVA_HOME` at it |
| `mvnw: Permission denied` (Linux) | `chmod +x mvnw` (Git keeps the bit, but some zip downloads drop it) |

## Status

Verified locally with JDK 25:

- **24 tests passing** (`./mvnw test`): 17 unit tests + 7 integration tests against the local stub.
- Real runs against the demo API:

| Run | Requests | KO | p95 | Verdict |
|---|---|---|---|---|
| `ExampleSimulation` (1 user) | 1 | 0 | 1,256 ms | pass |
| `EcommerceSimulation` `profile=load rate=1 duration=10s` (earlier run) | 108 | 0 | 855 ms | pass |
| `EcommerceSimulation` `profile=load rate=1 duration=30s` | 315 | 0 | 3,717 ms | **fail on p95**, as designed: the API was slow at that moment |
| `SmokeSimulation` (1 user, cold connections) | 3 | 0 | 4,174 ms | **fail on p95**, same reason (passes with the CI setting `P95_MS=10000`) |
| Invalid input (`-Dusers=ten`, unknown class, PowerShell without quotes) | 0 | – | – | fails before the first request, with the messages in [Troubleshooting](#troubleshooting) |

**Not verified yet:** the Docker image build and the Jenkins pipeline. Both follow the documented
syntax, but neither was run on this machine. The GitHub Actions workflow runs on the first push.

## Roadmap

- [x] Layered structure: endpoints, scenarios, simulations, base simulation
- [x] Validated configuration from `-D` flags and env vars
- [x] Load profiles: smoke, load, stress, spike
- [x] Global and per-request SLOs
- [x] Unit tests, plus integration tests against a local stub with negative cases
- [x] Commented first example and step-by-step guide
- [x] Docker, Jenkins and GitHub Actions with a quality gate
- [ ] Compare each run with a stored baseline and fail on regression
- [ ] Real-time metrics in Grafana (Gatling → Prometheus or InfluxDB)
- [ ] Distributed runs on AWS ECS/Fargate using the Docker image

## References

**Gatling documentation**
- [Simulation](https://docs.gatling.io/concepts/simulation/) · [Scenario](https://docs.gatling.io/concepts/scenario/) · [HTTP request](https://docs.gatling.io/reference/script/http/request/) · [HTTP protocol](https://docs.gatling.io/reference/script/http/protocol/)
- [Injection (open and closed models)](https://docs.gatling.io/concepts/injection/)
- [Checks](https://docs.gatling.io/concepts/checks/) · [Assertions](https://docs.gatling.io/concepts/assertions/) · [Feeders](https://docs.gatling.io/concepts/session/feeders/)
- [Passing parameters](https://docs.gatling.io/guides/optimize-scripts/passing-parameters/) · [Configuration](https://docs.gatling.io/concepts/configuration/)
- [Maven plugin](https://docs.gatling.io/integrations/build-tools/maven-plugin/) · [HTML reports](https://docs.gatling.io/reference/stats/reports/oss/) · [Release notes](https://docs.gatling.io/release-notes/gatling/)

**Background**
- B. Schroeder, A. Wierman, M. Harchol-Balter, [*Open Versus Closed: A Cautionary Tale*](https://www.usenix.org/conference/nsdi-06/open-versus-closed-cautionary-tale), NSDI 2006: why the workload model changes the result.
- Google, *Site Reliability Engineering*, [chapter 4: Service Level Objectives](https://sre.google/sre-book/service-level-objectives/): why to use percentiles rather than averages.

**Tooling**
- [Maven Wrapper](https://maven.apache.org/tools/wrapper/) · [ScalaTest Maven plugin](https://www.scalatest.org/user_guide/using_the_scalatest_maven_plugin) · [actions/setup-java](https://github.com/actions/setup-java) · [Dependabot options](https://docs.github.com/en/code-security/dependabot/working-with-dependabot/dependabot-options-reference) · [Gatling Jenkins plugin](https://plugins.jenkins.io/gatling/) · [Cloudflare Workers static assets](https://developers.cloudflare.com/workers/static-assets/)
