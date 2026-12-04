package perf.core

import io.gatling.core.Predef._
import io.gatling.core.structure.ScenarioBuilder
import io.gatling.http.Predef._
import perf.config.TestConfig

/** What every simulation shares: config, HTTP protocol, pass/fail criteria and load profile.
  *
  * A simulation only has to say *which* scenarios to run:
  * {{{
  * class MySimulation extends BaseSimulation {
  *   run(MyScenarios.myScenario)
  * }
  * }}}
  */
abstract class BaseSimulation extends Simulation {

  protected val config: TestConfig = TestConfig.current

  protected val httpProtocol = http
    .baseUrl(config.baseUrl)
    .acceptHeader("application/json")
    .userAgentHeader("qa-perf-gatling")

  /** The run fails (exit code 2, red CI) when one of these is broken.
    * Override and append to add per-request SLOs (see EcommerceSimulation).
    */
  protected def assertions: Seq[Assertion] = Seq(
    global.failedRequests.percent.lte(config.maxErrorPercent),
    global.responseTime.percentile(95).lt(config.p95Ms)
  )

  /** Injects the configured load profile into each scenario and registers the run. */
  protected def run(scenarios: ScenarioBuilder*): SetUp =
    setUp(scenarios.map(_.inject(config.profile.injection(config))): _*)
      .protocols(httpProtocol)
      .assertions(assertions)

  before {
    println(s"[${getClass.getSimpleName}] ${config.summary}")
  }
}
