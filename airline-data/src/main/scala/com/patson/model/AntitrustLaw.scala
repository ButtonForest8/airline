package com.patson.model

object AntitrustLaw {
  val ROUTE_COUNT_EXEMPTION = 20

  def maximumMarketShare(country: Country): Double = {
    val economicSize = country.airportPopulation.toLong * country.income.toLong
    if (economicSize <= 0 || economicSize < 100_000_000_000L) {
      1.0
    } else if (economicSize < 1_000_000_000_000L) {
      0.8
    } else if (economicSize < 5_000_000_000_000L) {
      0.7
    } else {
      0.5
    }
  }

  def restrictionReason(
      country: Country,
      airlineRouteCount: Int,
      airlineId: Int,
      additionalCapacity: Long,
      marketShare: Option[CountryMarketShare]
  ): Option[String] = {
    if (airlineRouteCount < ROUTE_COUNT_EXEMPTION || additionalCapacity <= 0) {
      return None
    }

    val totalPassengers = marketShare.toList.flatMap(_.airlineShares.values).foldLeft(BigInt(0))(_ + _)
    if (totalPassengers == 0) {
      return None
    }

    val airlinePassengers = BigInt(marketShare.flatMap(_.airlineShares.get(airlineId)).getOrElse(0L))
    val projectedShare = (airlinePassengers + additionalCapacity).toDouble / (totalPassengers + additionalCapacity).toDouble
    val maximumShare = maximumMarketShare(country)

    if (projectedShare > maximumShare) {
      Some(s"Local antitrust law in ${country.name} caps market share at ${Math.round(maximumShare * 100)}%. This expansion would reach ${Math.round(projectedShare * 100)}%.")
    } else {
      None
    }
  }
}
