package com.patson.data

import com.patson.data.Constants._
import com.patson.model.economy._

import java.sql.{ResultSet, Types}
import scala.collection.mutable.ListBuffer

object WorldEconomySource {
  Meta.economySchema

  private def read(resultSet: ResultSet): WorldEconomy = WorldEconomy(
    cycle = resultSet.getInt("cycle"),
    phase = EconomyPhase.byName(resultSet.getString("phase")),
    phaseEndCycle = resultSet.getInt("phase_end_cycle"),
    trend = resultSet.getDouble("trend"),
    activity = resultSet.getDouble("activity"),
    shock = Option(resultSet.getString("shock")).flatMap(EconomyShock.byName).map { kind =>
      ActiveShock(kind, resultSet.getDouble("shock_severity"), resultSet.getInt("shock_start_cycle"), resultSet.getInt("shock_end_cycle"))
    }
  )

  private def loadByQuery(query: String, parameters: Int*): List[WorldEconomy] = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement(query)
      try {
        parameters.zipWithIndex.foreach { case (parameter, index) => statement.setInt(index + 1, parameter) }
        val resultSet = statement.executeQuery()
        val result = ListBuffer[WorldEconomy]()
        while (resultSet.next()) result += read(resultSet)
        result.toList
      } finally {
        statement.close()
      }
    } finally {
      connection.close()
    }
  }

  def loadLatest(): Option[WorldEconomy] = loadByQuery(s"SELECT * FROM $WORLD_ECONOMY_TABLE ORDER BY cycle DESC LIMIT 1").headOption

  /** the latest known state up to that week. An older game has none before its first week is simulated, so that week is a normal one */
  def loadForCycle(cycle: Int): WorldEconomy =
    loadByQuery(s"SELECT * FROM $WORLD_ECONOMY_TABLE WHERE cycle <= ? ORDER BY cycle DESC LIMIT 1", cycle).headOption
      .getOrElse(WorldEconomy.start(cycle))

  def loadFrom(cycle: Int): List[WorldEconomy] = loadByQuery(s"SELECT * FROM $WORLD_ECONOMY_TABLE WHERE cycle >= ? ORDER BY cycle", cycle)

  def save(economies: List[WorldEconomy]): Unit = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement(s"REPLACE INTO $WORLD_ECONOMY_TABLE" +
        "(cycle, phase, phase_end_cycle, trend, activity, shock, shock_severity, shock_start_cycle, shock_end_cycle) VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)")
      try {
        economies.foreach { economy =>
          statement.setInt(1, economy.cycle)
          statement.setString(2, economy.phase.toString)
          statement.setInt(3, economy.phaseEndCycle)
          statement.setDouble(4, economy.trend)
          statement.setDouble(5, economy.activity)
          economy.shock match {
            case Some(shock) =>
              statement.setString(6, shock.kind.toString)
              statement.setDouble(7, shock.severity)
              statement.setInt(8, shock.startCycle)
              statement.setInt(9, shock.endCycle)
            case None =>
              statement.setNull(6, Types.VARCHAR)
              statement.setNull(7, Types.DOUBLE)
              statement.setNull(8, Types.INTEGER)
              statement.setNull(9, Types.INTEGER)
          }
          statement.addBatch()
        }
        statement.executeBatch()
      } finally {
        statement.close()
      }
    } finally {
      connection.close()
    }
  }

  def deleteBefore(cycle: Int): Unit = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement(s"DELETE FROM $WORLD_ECONOMY_TABLE WHERE cycle < ?")
      try {
        statement.setInt(1, cycle)
        statement.executeUpdate()
      } finally {
        statement.close()
      }
    } finally {
      connection.close()
    }
  }
}
