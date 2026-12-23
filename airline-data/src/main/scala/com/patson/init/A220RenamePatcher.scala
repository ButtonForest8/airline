package com.patson.init

import com.patson.data.Constants.AIRPLANE_MODEL_TABLE
import com.patson.data.Meta
import com.patson.model.airplane.Model

import scala.concurrent.Await
import scala.concurrent.duration.Duration

/**
  * Renames the Bombardier CS100 and CS300 of an existing save to the Airbus A220-100 and A220-300. The model ids stay the
  * same, so airplanes, orders, configurations and routes are not affected. Safe to run more than once.
  * Restart the simulation and the web server afterwards, as both cache the airplane models.
  */
object A220RenamePatcher extends App {
  patchNames()
  Await.result(actorSystem.terminate(), Duration.Inf)

  def patchNames() : Unit = {
    val connection = Meta.getConnection()
    try {
      connection.setAutoCommit(false)
      val statement = connection.prepareStatement(s"UPDATE $AIRPLANE_MODEL_TABLE SET name = ?, family = ?, manufacturer = ?, country_code = ? WHERE name = ?")
      val updatedCount = List("Bombardier CS100" -> "Airbus A220-100", "Bombardier CS300" -> "Airbus A220-300").map {
        case (oldName, newName) =>
          val model = Model.modelByName(newName)
          statement.setString(1, model.name)
          statement.setString(2, model.family)
          statement.setString(3, model.manufacturer.name)
          statement.setString(4, model.manufacturer.countryCode)
          statement.setString(5, oldName)
          statement.executeUpdate()
      }.sum
      statement.close()
      connection.commit()
      println(s"Renamed $updatedCount airplane models")
    } finally {
      connection.close()
    }
  }
}
