package com.patson.init

import com.patson.data.Constants.AIRPLANE_MODEL_TABLE
import com.patson.data.Meta
import com.patson.model.airplane.Model

import scala.concurrent.Await
import scala.concurrent.duration.Duration

/**
  * Copies the fuel burn of Model.models to an existing save, and touches nothing else. Safe to run more than once.
  * Restart the simulation and the web server afterwards, as both cache the airplane models.
  */
object FuelBurnPatcher extends App {
  patchFuelBurn()
  Await.result(actorSystem.terminate(), Duration.Inf)

  def patchFuelBurn() : Unit = {
    val connection = Meta.getConnection()
    try {
      connection.setAutoCommit(false)
      val statement = connection.prepareStatement(s"UPDATE $AIRPLANE_MODEL_TABLE SET fuel_burn = ? WHERE name = ? AND fuel_burn <> ?")
      val updatedCount = Model.models.map { model =>
        statement.setInt(1, model.fuelBurn)
        statement.setString(2, model.name)
        statement.setInt(3, model.fuelBurn)
        statement.executeUpdate()
      }.sum
      statement.close()
      connection.commit()
      println(s"Updated the fuel burn of $updatedCount airplane models")
    } finally {
      connection.close()
    }
  }
}
