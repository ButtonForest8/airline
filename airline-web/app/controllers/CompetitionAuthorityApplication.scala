package controllers

import com.patson.data.{CountrySource, LinkSource}
import com.patson.model.AntitrustLaw
import controllers.AuthenticationObject.AuthenticatedAirline
import javax.inject.Inject
import play.api.libs.json.Json
import play.api.mvc.{AbstractController, ControllerComponents}

class CompetitionAuthorityApplication @Inject()(cc: ControllerComponents) extends AbstractController(cc) {
  def getStatus(airlineId: Int) = AuthenticatedAirline(airlineId) { request =>
    val routes = LinkSource.loadFlightLinksByAirlineId(request.user.id)
    val routeCount = routes.size
    val countryCodes = routes
      .map(_.from.countryCode)
      .distinct
      .sorted

    val statuses = countryCodes.map { countryCode =>
      CountrySource.loadCountryByCode(countryCode) match {
        case None => Json.obj(
          "countryCode" -> countryCode,
          "status" -> "Unable to load local authority rules"
        )
        case Some(country) =>
        val marketShare = CountrySource.loadMarketSharesByCountryCode(countryCode)
        val totalPassengers = marketShare.toList
          .flatMap(_.airlineShares.values)
          .foldLeft(BigInt(0))(_ + _)
        val airlinePassengers = BigInt(marketShare.flatMap(_.airlineShares.get(request.user.id)).getOrElse(0L))
        val currentShare =
          if (totalPassengers <= 0) None
          else Some(BigDecimal(airlinePassengers) * 100 / BigDecimal(totalPassengers))
        val maximumShare = BigDecimal(AntitrustLaw.maximumMarketShare(country).toString) * 100
        val status =
          if (routeCount < AntitrustLaw.ROUTE_COUNT_EXEMPTION) "Exempt by airline size"
          else currentShare match {
            case None => "Waiting for passenger data"
            case Some(share) if share >= maximumShare => "At or above the local cap"
            case Some(_) => "Below the local cap"
          }

        Json.obj(
          "countryCode" -> countryCode,
          "countryName" -> country.name,
          "currentSharePercent" -> currentShare,
          "maximumSharePercent" -> maximumShare,
          "routeCount" -> routeCount,
          "routeCountExemption" -> AntitrustLaw.ROUTE_COUNT_EXEMPTION,
          "status" -> status
        )
      }
    }

    Ok(Json.obj("statuses" -> statuses))
  }
}
