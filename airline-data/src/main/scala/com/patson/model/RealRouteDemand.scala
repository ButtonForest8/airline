package com.patson.model

import scala.io.Source

/**
  * Real passenger numbers of domestic and international routes around the world, as the demand formula is far off in many places
  * (resources/real-route-passengers.csv, sources are listed per route).
  *
  * Some countries only publish a national total. Their routes are marked as an estimate: the total is spread over the routes
  * in the shape of the demand formula, with more for big airports and less for short hops.
  * What is still too high, too low or unchecked is in airline-data/real-route-demand-readme.md.
  *
  * The file has passengers per year in both directions. A passenger in the game takes up a seat on a round trip, so two real passengers are one in the game.
  */
object RealRouteDemand {
  /** Share of the real traffic that becomes demand. Real numbers include connecting passengers, and the biggest domestic markets are at about a third as well */
  val TRAFFIC_SHARE = 1.0 / 3

  /** Countries that are this hostile to each other, or more, have no traffic between them in the game */
  val HOSTILE_RELATIONSHIP = -3

  private lazy val annualPassengersByRoute : Map[String, Map[String, Int]] = {
    val source = Source.fromInputStream(getClass.getResourceAsStream("/real-route-passengers.csv"), "UTF-8")
    try {
      source.getLines().drop(1).filter(_.trim.nonEmpty).toList.flatMap { line =>
        val columns = line.split(",")
        val (airport1, airport2, passengers) = (columns(0).trim, columns(1).trim, columns(2).trim.toInt)
        List((airport1, airport2, passengers), (airport2, airport1, passengers))
      }.groupBy(_._1).map {
        case (fromIata, routes) => (fromIata, routes.map(route => (route._2, route._3)).toMap)
      }
    } finally {
      source.close()
    }
  }

  /** Weekly demand of one passenger type from one airport to the other. Travelers are split evenly over both home airports, and over business and tourists */
  def weeklyDemand(fromAirport : Airport, toAirport : Airport, relationship : Int) : Option[Double] = {
    if (relationship <= HOSTILE_RELATIONSHIP && fromAirport.countryCode != toAirport.countryCode) {
      None
    } else {
      annualPassengersByRoute.get(fromAirport.iata).flatMap(_.get(toAirport.iata)).map(_ / 52.0 / 2 * TRAFFIC_SHARE / 4)
    }
  }
}
