package perf.feeders

import io.gatling.core.Predef._

/** Test data. Each feeder puts its CSV columns into the virtual user's session.
  *
  *  - `random`   : each user gets a random line (realistic traffic mix)
  *  - `circular` : lines in order, starting again at the end (never runs out)
  */
object Feeders {

  val products    = csv("data/products.csv").random
  val searchTerms = csv("data/search-terms.csv").random
  val users       = csv("data/users.csv").circular
}
