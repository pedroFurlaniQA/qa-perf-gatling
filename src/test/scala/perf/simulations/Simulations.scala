package perf.simulations

import io.gatling.core.Predef._
import perf.core.BaseSimulation
import perf.scenarios.Scenarios

/** Every read endpoint once. Default of `./mvnw gatling:test` and of CI on each push. */
class SmokeSimulation extends BaseSimulation {
  run(Scenarios.smoke)
}

/** Realistic traffic: people browsing and people buying, at the same time.
  * Pick the load shape with `-Dprofile=load|stress|spike`.
  */
class EcommerceSimulation extends BaseSimulation {

  /** Global SLOs from BaseSimulation, plus a stricter one for the step that makes money:
    * a few slow searches are tolerable, a failed checkout is not.
    */
  override protected def assertions: Seq[Assertion] =
    super.assertions :+ details("Checkout").failedRequests.count.is(0L)

  run(Scenarios.browse, Scenarios.purchase)
}
