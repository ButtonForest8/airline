package com.patson.data

import com.patson.data.Constants._
import com.patson.model.bank.{Arrears, ArrearsKind, Protection}

import java.sql.PreparedStatement
import scala.collection.mutable.ListBuffer

object InsolvencySource {
  Meta.insolvencySchema

  private def execute[T](query: String)(body: PreparedStatement => T): T = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement(query)
      try body(statement) finally statement.close()
    } finally {
      connection.close()
    }
  }

  def loadArrears(airlineId: Int): List[Arrears] = loadAllArrears(Some(airlineId)).getOrElse(airlineId, List.empty)

  /** by airline, in the order in which they are paid */
  def loadAllArrears(airlineId: Option[Int] = None): Map[Int, List[Arrears]] =
    execute("SELECT * FROM " + PAYMENT_ARREARS_TABLE + airlineId.map(_ => " WHERE airline = ?").getOrElse("")) { statement =>
      airlineId.foreach(statement.setInt(1, _))
      val resultSet = statement.executeQuery()
      val result = ListBuffer[(Int, Arrears)]()
      while (resultSet.next()) {
        result += resultSet.getInt("airline") -> Arrears(ArrearsKind.withName(resultSet.getString("kind")), resultSet.getInt("reference"),
          resultSet.getString("label"), resultSet.getLong("amount"), resultSet.getInt("since_cycle"))
      }
      result.toList.groupBy(_._1).map { case (id, entries) => id -> entries.map(_._2).sortBy(entry => (entry.kind.id, entry.sinceCycle)) }
    }

  private def bind(statement: PreparedStatement, airlineId: Int, entry: Arrears): Unit = {
    statement.setInt(1, airlineId)
    statement.setString(2, entry.kind.toString)
    statement.setInt(3, entry.reference)
    statement.setString(4, entry.label)
    statement.setLong(5, entry.amount)
    statement.setInt(6, entry.sinceCycle)
  }

  private val INSERT = "INTO " + PAYMENT_ARREARS_TABLE + "(airline, kind, reference, label, amount, since_cycle) VALUES(?, ?, ?, ?, ?, ?)"

  /** replaces what the given entries were before with what is left of them, and leaves all others alone */
  def updateArrears(airlineId: Int, before: List[Arrears], after: List[Arrears]): Unit = {
    val remaining = after.map(entry => (entry.kind, entry.reference)).toSet
    before.filterNot(entry => remaining.contains((entry.kind, entry.reference))).foreach(deleteArrears(airlineId, _))
    if (after.nonEmpty) execute("REPLACE " + INSERT) { statement =>
      after.foreach { entry =>
        bind(statement, airlineId, entry)
        statement.executeUpdate()
      }
    }
  }

  /** a further claim of the same creditor is added to the first */
  def addArrears(airlineId: Int, entry: Arrears): Unit =
    execute("INSERT " + INSERT + " ON DUPLICATE KEY UPDATE amount = amount + VALUES(amount)") { statement =>
      bind(statement, airlineId, entry)
      statement.executeUpdate()
    }

  def deleteArrears(airlineId: Int, entry: Arrears): Unit =
    execute("DELETE FROM " + PAYMENT_ARREARS_TABLE + " WHERE airline = ? AND kind = ? AND reference = ?") { statement =>
      statement.setInt(1, airlineId)
      statement.setString(2, entry.kind.toString)
      statement.setInt(3, entry.reference)
      statement.executeUpdate()
    }

  def deleteAllArrears(airlineId: Int): Unit = deleteRows(PAYMENT_ARREARS_TABLE, airlineId)

  private def deleteRows(table: String, airlineId: Int): Unit =
    execute("DELETE FROM " + table + " WHERE airline = ?") { statement =>
      statement.setInt(1, airlineId)
      statement.executeUpdate()
    }

  /** the current or latest protection of every airline that ever had one */
  def loadAllProtections(airlineId: Option[Int] = None): Map[Int, Protection] =
    execute("SELECT * FROM " + AIRLINE_PROTECTION_TABLE + airlineId.map(_ => " WHERE airline = ?").getOrElse("")) { statement =>
      airlineId.foreach(statement.setInt(1, _))
      val resultSet = statement.executeQuery()
      val result = ListBuffer[Protection]()
      while (resultSet.next()) {
        val emerged = resultSet.getInt("emerged_cycle")
        val emergedCycle = if (resultSet.wasNull()) None else Some(emerged)
        result += Protection(resultSet.getInt("airline"), resultSet.getInt("filed_cycle"), resultSet.getBoolean("involuntary"), emergedCycle)
      }
      result.map(protection => protection.airlineId -> protection).toMap
    }

  def loadProtection(airlineId: Int): Option[Protection] = loadAllProtections(Some(airlineId)).get(airlineId)
  def isProtected(airlineId: Int): Boolean = loadProtection(airlineId).exists(_.isActive)

  def saveProtection(protection: Protection): Unit =
    execute("REPLACE INTO " + AIRLINE_PROTECTION_TABLE + "(airline, filed_cycle, involuntary, emerged_cycle) VALUES(?, ?, ?, ?)") { statement =>
      statement.setInt(1, protection.airlineId)
      statement.setInt(2, protection.filedCycle)
      statement.setBoolean(3, protection.involuntary)
      statement.setObject(4, protection.emergedCycle.map(Int.box).orNull)
      statement.executeUpdate()
    }

  /** Under protection debts stand still: every date moves a week along with the calendar, so nothing falls due and no interest accrues */
  def freezeDebts(airlineId: Int): Unit = {
    execute("UPDATE " + LOAN_TABLE + " SET creation_cycle = creation_cycle + 1, last_payment_cycle = last_payment_cycle + 1 WHERE airline = ?") { statement =>
      statement.setInt(1, airlineId)
      statement.executeUpdate()
    }
    execute("UPDATE " + CORPORATE_BOND_TABLE + " SET issue_cycle = issue_cycle + 1, settlement_cycle = settlement_cycle + 1, " +
      "maturity_cycle = maturity_cycle + 1, last_payment_cycle = last_payment_cycle + 1, first_call_cycle = first_call_cycle + 1 WHERE airline = ?") { statement =>
      statement.setInt(1, airlineId)
      statement.executeUpdate()
    }
  }

  def deleteByAirline(airlineId: Int): Unit = {
    deleteAllArrears(airlineId)
    deleteRows(AIRLINE_PROTECTION_TABLE, airlineId)
  }
}
