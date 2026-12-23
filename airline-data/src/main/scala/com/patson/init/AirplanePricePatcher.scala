package com.patson.init

import com.patson.data.Constants.{AIRPLANE_MODEL_DISCOUNT_TABLE, AIRPLANE_MODEL_TABLE, AIRPLANE_TABLE}
import com.patson.data.Meta
import com.patson.model.airplane.{DiscountReason, DiscountType, Model}

import scala.concurrent.Await
import scala.concurrent.duration.Duration

/**
  * Copies the prices of Model.models to an existing save. Existing airplanes are revalued by the same factor, so that they
  * cannot be sold for more than a new one costs. Signed leases keep their rent. Also ends the low
  * demand price discounts, which are no longer given. Safe to run more than once.
  * Restart the simulation and the web server afterwards, as both cache the airplane models.
  */
object AirplanePricePatcher extends App {
  patchPrices()
  Await.result(actorSystem.terminate(), Duration.Inf)

  def patchPrices() : Unit = {
    val connection = Meta.getConnection()
    try {
      connection.setAutoCommit(false)
      val select = connection.prepareStatement(s"SELECT id, price FROM $AIRPLANE_MODEL_TABLE WHERE name = ?")
      val updateModel = connection.prepareStatement(s"UPDATE $AIRPLANE_MODEL_TABLE SET price = ? WHERE id = ?")
      val updateAirplanes = connection.prepareStatement(
        s"UPDATE $AIRPLANE_TABLE SET value = ROUND(value * ?), depreciation_rate = ROUND(depreciation_rate * ?) WHERE model = ?")
      var modelCount, airplaneCount = 0
      Model.models.foreach { model =>
        select.setString(1, model.name)
        val resultSet = select.executeQuery()
        if (resultSet.next()) {
          val id = resultSet.getInt("id")
          val oldPrice = resultSet.getInt("price")
          if (oldPrice != model.price && oldPrice > 0) {
            val factor = model.price.toDouble / oldPrice
            updateModel.setInt(1, model.price)
            updateModel.setInt(2, id)
            modelCount += updateModel.executeUpdate()
            updateAirplanes.setDouble(1, factor)
            updateAirplanes.setDouble(2, factor)
            updateAirplanes.setInt(3, id)
            airplaneCount += updateAirplanes.executeUpdate()
          }
        }
        resultSet.close()
      }
      val deleteDiscounts = connection.prepareStatement(s"DELETE FROM $AIRPLANE_MODEL_DISCOUNT_TABLE WHERE discount_type = ? AND discount_reason = ?")
      deleteDiscounts.setInt(1, DiscountType.PRICE.id)
      deleteDiscounts.setInt(2, DiscountReason.LOW_DEMAND.id)
      val discountCount = deleteDiscounts.executeUpdate()
      List(deleteDiscounts, select, updateModel, updateAirplanes).foreach(_.close())
      connection.commit()
      println(s"Updated the price of $modelCount airplane models and the value of $airplaneCount airplanes, removed $discountCount low demand price discounts")
    } finally {
      connection.close()
    }
  }
}
