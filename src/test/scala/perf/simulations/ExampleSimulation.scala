package perf.simulations

import io.gatling.core.Predef._
import io.gatling.http.Predef._
import perf.core.BaseSimulation

/** START HERE. The smallest complete test, in one file, to copy when you write your own.
  *
  * Run it:
  *   ./mvnw gatling:test -Dgatling.simulationClass=perf.simulations.ExampleSimulation
  *
  * What you get for free from BaseSimulation:
  *   - `baseUrl`, users, load profile and thresholds read from -D flags or env vars
  *   - the HTTP protocol (JSON accept header, user agent)
  *   - pass/fail assertions: error % and p95 response time
  *
  * The README section "Write your first test" rebuilds this file step by step.
  */
class ExampleSimulation extends BaseSimulation {

  // 1. TEST DATA ----------------------------------------------------------------
  // One column per variable. Each virtual user takes a random line.
  // When the data is shared by many tests, move it to perf/feeders/Feeders.scala.
  private val terms = csv("data/search-terms.csv").random

  // 2. REQUEST -----------------------------------------------------------------
  // Name it (it is the line in the report), call the endpoint, check the answer.
  // #{searchTerm} comes from the CSV column with the same name.
  // When another test needs this request, move it to perf/endpoints/Endpoints.scala.
  private val searchProducts =
    http("Search products")
      .get("/products")
      .queryParam("search", "#{searchTerm}")
      .check(status.is(200))                                // the call worked
      .check(jsonPath("$.products[*].id").count.gt(0))      // and returned something
      .check(jsonPath("$.products[0].name").saveAs("first")) // keep a value for later steps

  // 3. SCENARIO ----------------------------------------------------------------
  // What ONE virtual user does, in order. pause() is the user's think time.
  private val searchScenario =
    scenario("Search")
      .feed(terms)
      .exec(searchProducts)
      .pause(1)
      .exec { session =>
        // Plain Scala with access to the session: handy to debug a value once.
        // println(s"${session("searchTerm").as[String]} -> ${session("first").as[String]}")
        session
      }

  // 4. RUN ---------------------------------------------------------------------
  // Injects the load profile (-Dprofile, default smoke) and applies the assertions.
  run(searchScenario)
}
