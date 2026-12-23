package models

import com.patson.data.Constants.LINK_CONSUMPTION_TABLE
import com.patson.data.Meta
import com.patson.model.TransportType
import play.api.libs.json.{Json, Writes}

import scala.collection.mutable.ListBuffer

/**
 * An airline's flown traffic in one week; cancelled flights are left out, except in scheduledFlights.
 *
 * @param seatKilometers      ASK: seats flown times distance
 * @param passengerKilometers RPK: seats sold times distance
 */
case class OperatingStatistics(cycle: Int, scheduledFlights: Long, flights: Long, delayedFlights: Long, passengers: Long,
                               flightKilometers: Long, seatKilometers: Long, passengerKilometers: Long)

object OperatingStatistics {
  implicit val writes: Writes[OperatingStatistics] = Json.writes[OperatingStatistics]

  /** Every week still in the route history, oldest first. Summed in the database, as the history can hold years of weeks for each route */
  def loadByAirline(airlineId: Int): List[OperatingStatistics] = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement(
        "SELECT cycle, SUM(frequency) AS scheduled_flights, SUM(flown) AS flights, SUM(late) AS delayed_flights, SUM(sold) AS passengers, " +
          "SUM(flown * distance) AS flight_km, SUM(capacity * flown / frequency * distance) AS seat_km, SUM(sold * distance) AS passenger_km " +
          "FROM (SELECT cycle, distance, frequency, frequency - cancellation_count AS flown, minor_delay_count + major_delay_count AS late, " +
          "capacity_economy + capacity_business + capacity_first AS capacity, " +
          "sold_seats_economy + sold_seats_business + sold_seats_first AS sold " +
          "FROM " + LINK_CONSUMPTION_TABLE + " WHERE airline = ? AND transport_type = ? AND frequency > 0) routes GROUP BY cycle ORDER BY cycle")
      statement.setInt(1, airlineId)
      statement.setInt(2, TransportType.FLIGHT.id)
      val resultSet = statement.executeQuery()
      val statistics = ListBuffer[OperatingStatistics]()
      while (resultSet.next()) {
        statistics += OperatingStatistics(
          cycle = resultSet.getInt("cycle"),
          scheduledFlights = resultSet.getLong("scheduled_flights"),
          flights = resultSet.getLong("flights"),
          delayedFlights = resultSet.getLong("delayed_flights"),
          passengers = resultSet.getLong("passengers"),
          flightKilometers = resultSet.getLong("flight_km"),
          seatKilometers = Math.round(resultSet.getDouble("seat_km")),
          passengerKilometers = resultSet.getLong("passenger_km"))
      }
      resultSet.close()
      statement.close()
      statistics.toList
    } finally {
      connection.close()
    }
  }
}
