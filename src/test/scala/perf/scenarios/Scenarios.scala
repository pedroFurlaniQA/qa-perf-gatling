package perf.scenarios

import io.gatling.core.Predef._
import perf.config.TestConfig
import perf.endpoints.{AuthApi, CartApi, ProductApi, SessionApi}
import perf.feeders.Feeders

/** User journeys: endpoints chained in the order a real user calls them,
  * with think time (`pause`) between steps.
  */
object Scenarios {

  private val config = TestConfig.current
  import config.{pauseMax, pauseMin}

  /** The fastest "is it up?" check: every read endpoint once, no think time. */
  val smoke =
    scenario("Smoke")
      .feed(Feeders.products)
      .exec(SessionApi.create)
      .exec(ProductApi.list)
      .exec(ProductApi.byId)

  /** Most users only look around. */
  val browse =
    scenario("Browse")
      .feed(Feeders.searchTerms)
      .feed(Feeders.products)
      .exec(SessionApi.create)
      .pause(pauseMin, pauseMax)
      .exec(ProductApi.list)
      .pause(pauseMin, pauseMax)
      .exec(ProductApi.search)
      .pause(pauseMin, pauseMax)
      .exec(ProductApi.byId)

  /** A few users buy: the full journey, and the only one that writes data. */
  val purchase =
    scenario("Purchase")
      .feed(Feeders.users)
      .feed(Feeders.products)
      .exec(SessionApi.create)
      .exec(AuthApi.login)
      .pause(pauseMin, pauseMax)
      .exec(ProductApi.byId)
      .pause(pauseMin, pauseMax)
      .exec(CartApi.addProduct)
      .pause(pauseMin, pauseMax)
      .exec(CartApi.checkout)
}
