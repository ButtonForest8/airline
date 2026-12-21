package com.patson.data

import com.patson.data.Constants._
import com.patson.model.airplane.AircraftLease
import com.patson.util.AirplaneOwnershipCache

import java.sql.{PreparedStatement, ResultSet}
import scala.collection.mutable.ListBuffer

object LeaseSource {
  Meta.leaseSchema

  private[this] val COLUMNS = List("lease_airplane", "lease_term", "lease_commencement", "lease_weekly_rent", "lease_discount_rate",
    "lease_liability", "lease_rou_asset", "lease_payments_made", "lease_deposit", "lease_auto_renew")

  private[data] def read(resultSet: ResultSet): Option[AircraftLease] = {
    resultSet.getInt("lease_airplane")
    if (resultSet.wasNull()) None
    else Some(AircraftLease(
      termWeeks = resultSet.getInt("lease_term"),
      commencementCycle = resultSet.getInt("lease_commencement"),
      weeklyRent = resultSet.getLong("lease_weekly_rent"),
      discountRate = resultSet.getDouble("lease_discount_rate"),
      liability = resultSet.getLong("lease_liability"),
      rouAsset = resultSet.getLong("lease_rou_asset"),
      paymentsMade = resultSet.getInt("lease_payments_made"),
      deposit = resultSet.getLong("lease_deposit"),
      autoRenew = resultSet.getBoolean("lease_auto_renew")
    ))
  }

  private def bind(statement: PreparedStatement, airplaneId: Int, lease: AircraftLease): Unit = {
    statement.setInt(1, airplaneId)
    statement.setInt(2, lease.termWeeks)
    statement.setInt(3, lease.commencementCycle)
    statement.setLong(4, lease.weeklyRent)
    statement.setDouble(5, lease.discountRate)
    statement.setLong(6, lease.liability)
    statement.setLong(7, lease.rouAsset)
    statement.setInt(8, lease.paymentsMade)
    statement.setLong(9, lease.deposit)
    statement.setBoolean(10, lease.autoRenew)
  }

  private def update[T](query: String)(body: PreparedStatement => T): T = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement(query)
      try body(statement) finally statement.close()
    } finally {
      connection.close()
    }
  }

  def insert(leases: List[(Int, AircraftLease)], ownerId: Int): Unit = {
    update("REPLACE INTO " + AIRCRAFT_LEASE_TABLE + COLUMNS.mkString("(", ", ", ")") + " VALUES" + COLUMNS.map(_ => "?").mkString("(", ",", ")")) { statement =>
      leases.foreach { case (airplaneId, lease) =>
        bind(statement, airplaneId, lease)
        statement.executeUpdate()
      }
    }
    AirplaneOwnershipCache.invalidate(ownerId)
  }

  /** writes the financial state only, so that it cannot undo an auto-renewal choice made while a cycle runs */
  def saveState(leases: List[(Int, AircraftLease)]): Unit = {
    update("UPDATE " + AIRCRAFT_LEASE_TABLE + " SET lease_commencement = ?, lease_weekly_rent = ?, lease_discount_rate = ?, " +
      "lease_liability = ?, lease_rou_asset = ?, lease_payments_made = ? WHERE lease_airplane = ?") { statement =>
      leases.foreach { case (airplaneId, lease) =>
        statement.setInt(1, lease.commencementCycle)
        statement.setLong(2, lease.weeklyRent)
        statement.setDouble(3, lease.discountRate)
        statement.setLong(4, lease.liability)
        statement.setLong(5, lease.rouAsset)
        statement.setInt(6, lease.paymentsMade)
        statement.setInt(7, airplaneId)
        statement.addBatch()
      }
      statement.executeBatch()
    }
  }

  def setAutoRenew(airplaneId: Int, autoRenew: Boolean): Unit = {
    update("UPDATE " + AIRCRAFT_LEASE_TABLE + " SET lease_auto_renew = ? WHERE lease_airplane = ?") { statement =>
      statement.setBoolean(1, autoRenew)
      statement.setInt(2, airplaneId)
      statement.executeUpdate()
    }
  }

  /** moves leases between airframes, used when two airplanes exchange their physical attributes */
  def swap(airplaneId1: Int, lease1: Option[AircraftLease], airplaneId2: Int, lease2: Option[AircraftLease], ownerId: Int): Unit = {
    update("DELETE FROM " + AIRCRAFT_LEASE_TABLE + " WHERE lease_airplane IN (?, ?)") { statement =>
      statement.setInt(1, airplaneId1)
      statement.setInt(2, airplaneId2)
      statement.executeUpdate()
    }
    insert(lease2.map(airplaneId1 -> _).toList ++ lease1.map(airplaneId2 -> _).toList, ownerId)
  }

  /** all leases of an airline, keyed by airplane id */
  def loadByAirline(airlineId: Int): Map[Int, AircraftLease] =
    loadAllByAirline(Some(airlineId)).getOrElse(airlineId, List.empty).toMap

  def loadAllByAirline(airlineId: Option[Int] = None): Map[Int, List[(Int, AircraftLease)]] = {
    val query = "SELECT a.owner, l.* FROM " + AIRCRAFT_LEASE_TABLE + " l JOIN " + AIRPLANE_TABLE + " a ON l.lease_airplane = a.id" +
      airlineId.map(_ => " WHERE a.owner = ?").getOrElse("")
    update(query) { statement =>
      airlineId.foreach(statement.setInt(1, _))
      val resultSet = statement.executeQuery()
      val result = ListBuffer[(Int, (Int, AircraftLease))]()
      while (resultSet.next()) {
        read(resultSet).foreach(lease => result += ((resultSet.getInt("owner"), (resultSet.getInt("lease_airplane"), lease))))
      }
      result.toList.groupBy(_._1).view.mapValues(_.map(_._2)).toMap
    }
  }
}
