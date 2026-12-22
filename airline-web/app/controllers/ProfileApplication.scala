package controllers

import com.patson.data.{AirlineSource, AirportSource, CycleSource}
import com.patson.model._
import com.patson.util.AirportCache
import controllers.AuthenticationObject.AuthenticatedAirline
import javax.inject.Inject
import models.Profile
import play.api.libs.json.Json
import play.api.mvc._

class ProfileApplication @Inject()(cc: ControllerComponents) extends AbstractController(cc) {
  def getProfile(airlineId : Int, airportId : Int) = AuthenticatedAirline(airlineId) { request =>
    request.user.getHeadQuarter() match {
      case Some(_) =>
        BadRequest("Cannot start again with an active HQ")
      case None =>
        val profile = Profile(AirportCache.getAirport(airportId, true).get)
        Ok(Json.obj("cash" -> profile.cash, "airportText" -> profile.airport.displayText))
    }
  }

  private[this] val buildHqWithProfileLock = new Object()
  def buildHqWithProfile(airlineId : Int, airportId : Int) = AuthenticatedAirline(airlineId) { request =>
    val airline = request.user
    buildHqWithProfileLock.synchronized {
      if (!airline.isInitialized) {
        val airport = AirportCache.getAirport(airportId, true).get
        val profile = Profile(airport)

        val base = AirlineBase(airline, airport, airport.countryCode, 1, CycleSource.loadCycle(), true)
        AirlineSource.saveAirlineBase(base)
        airline.setCountryCode(airport.countryCode)
        airline.setReputation(0)
        airline.setBalance(profile.cash)
        AirportSource.updateAirlineAppeal(airportId, airlineId, AirlineAppeal(loyalty = 0))

        airline.setInitialized(true)
        AirlineSource.saveAirlineInfo(airline, true)
        val updatedAirline = AirlineSource.loadAirlineById(airlineId, true)

        Ok(Json.toJson(updatedAirline))
      } else {
        BadRequest(s"${request.user} was already initialized")
      }
    }
  }
}
