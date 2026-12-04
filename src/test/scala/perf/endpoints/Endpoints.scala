package perf.endpoints

import io.gatling.core.Predef._
import io.gatling.http.Predef._

/** One request per endpoint of the API under test, with its checks.
  *
  * Rules of thumb:
  *  - a request is built only here, never inside a scenario;
  *  - every request checks the status and at least one field of the body;
  *  - whatever a later request needs is saved in the session with `saveAs`.
  */
object SessionApi {

  val create =
    http("Create session")
      .get("/session")
      .check(status.is(200))
      .check(jsonPath("$.sessionId").saveAs("sessionId"))
}

object AuthApi {

  /** Needs `username` and `password` in the session (see `Feeders.users`). */
  val login =
    http("Login")
      .post("/login")
      .formParam("username", "#{username}")
      .formParam("password", "#{password}")
      .check(status.is(200))
      .check(jsonPath("$.accessToken").saveAs("accessToken"))
}

object ProductApi {

  val list =
    http("List products")
      .get("/products")
      .check(status.is(200))
      .check(jsonPath("$.products[*].id").count.gt(0))

  /** Needs `searchTerm` in the session (see `Feeders.searchTerms`). */
  val search =
    http("Search products")
      .get("/products")
      .queryParam("search", "#{searchTerm}")
      .check(status.is(200))
      .check(jsonPath("$.products[*].id").count.gt(0))

  /** Needs `productId`; saves the whole product as `product` for the cart. */
  val byId =
    http("Get product")
      .get("/products/#{productId}")
      .check(status.is(200))
      .check(jsonPath("$.id").is("#{productId}"))
      .check(bodyString.saveAs("product"))
}

object CartApi {

  /** Needs `sessionId` and `product`. Body template: resources/bodies/cart.json */
  val addProduct =
    http("Add to cart")
      .post("/cart")
      .body(ElFileBody("bodies/cart.json"))
      .asJson
      .check(status.is(200))
      .check(jsonPath("$.message").is("Cart updated"))

  /** Needs `accessToken` as well: checkout is the only authenticated call. */
  val checkout =
    http("Checkout")
      .post("/checkout")
      .header("Authorization", "#{accessToken}")
      .body(ElFileBody("bodies/cart.json"))
      .asJson
      .check(status.is(200))
      .check(jsonPath("$.message").is("Checkout completed"))
}
