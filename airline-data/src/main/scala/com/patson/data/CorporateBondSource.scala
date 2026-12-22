package com.patson.data

import com.patson.data.Constants.CORPORATE_BOND_TABLE
import com.patson.model.bank.{BondCovenants, CorporateBond}

import scala.collection.mutable.ListBuffer

object CorporateBondSource {
  Meta.creditSchema

  private def insert(connection: java.sql.Connection, bond: CorporateBond): CorporateBond = {
    val statement = connection.prepareStatement(
      "INSERT INTO " + CORPORATE_BOND_TABLE +
        "(airline, principal, annual_yield, issue_cycle, settlement_cycle, maturity_cycle, last_payment_cycle, underwriting_fee, auto_renew, debt_limit, payout_limit, no_new_loans, first_call_cycle, junior) " +
        "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
      java.sql.Statement.RETURN_GENERATED_KEYS
    )
    try {
      statement.setInt(1, bond.airlineId)
      statement.setLong(2, bond.principal)
      statement.setBigDecimal(3, bond.annualYield.bigDecimal)
      statement.setInt(4, bond.issueCycle)
      statement.setInt(5, bond.settlementCycle)
      statement.setInt(6, bond.maturityCycle)
      statement.setInt(7, bond.lastPaymentCycle)
      statement.setLong(8, bond.underwritingFee)
      statement.setBoolean(9, bond.autoRenew)
      statement.setBigDecimal(10, bond.covenants.debtLimit.map(_.bigDecimal).orNull)
      statement.setBigDecimal(11, bond.covenants.payoutLimit.map(_.bigDecimal).orNull)
      statement.setBoolean(12, bond.covenants.noNewLoans)
      statement.setObject(13, bond.firstCallCycle.map(Int.box).orNull)
      statement.setBoolean(14, bond.junior)
      statement.executeUpdate()
      val keys = statement.getGeneratedKeys
      try {
        if (!keys.next()) {
          throw new IllegalStateException("Corporate bond was saved but the database did not return its generated id")
        }
        bond.copy(id = keys.getInt(1))
      } finally {
        keys.close()
      }
    } finally {
      statement.close()
    }
  }

  def save(bond: CorporateBond): CorporateBond = {
    val connection = Meta.getConnection()
    try {
      insert(connection, bond)
    } finally {
      connection.close()
    }
  }

  def rollover(maturedBondId: Int, renewal: CorporateBond): CorporateBond = {
    val connection = Meta.getConnection()
    try {
      val previousAutoCommit = connection.getAutoCommit
      connection.setAutoCommit(false)
      var committed = false
      try {
        val savedRenewal = insert(connection, renewal)
        val deleteStatement = connection.prepareStatement(
          "DELETE FROM " + CORPORATE_BOND_TABLE + " WHERE id = ?"
        )
        try {
          deleteStatement.setInt(1, maturedBondId)
          if (deleteStatement.executeUpdate() != 1) {
            throw new IllegalStateException(s"Matured corporate bond $maturedBondId was not found during rollover")
          }
        } finally {
          deleteStatement.close()
        }
        connection.commit()
        committed = true
        savedRenewal
      } finally {
        if (!committed) connection.rollback()
        connection.setAutoCommit(previousAutoCommit)
      }
    } finally {
      connection.close()
    }
  }

  def loadByAirline(airlineId: Int): List[CorporateBond] = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement(
        "SELECT * FROM " + CORPORATE_BOND_TABLE + " WHERE airline = ? ORDER BY settlement_cycle, maturity_cycle"
      )
      statement.setInt(1, airlineId)
      val resultSet = statement.executeQuery()
      val bonds = ListBuffer[CorporateBond]()
      while (resultSet.next()) {
        bonds += CorporateBond(
          airlineId = resultSet.getInt("airline"),
          principal = resultSet.getLong("principal"),
          annualYield = resultSet.getBigDecimal("annual_yield"),
          issueCycle = resultSet.getInt("issue_cycle"),
          settlementCycle = resultSet.getInt("settlement_cycle"),
          maturityCycle = resultSet.getInt("maturity_cycle"),
          lastPaymentCycle = resultSet.getInt("last_payment_cycle"),
          underwritingFee = resultSet.getLong("underwriting_fee"),
          autoRenew = resultSet.getBoolean("auto_renew"),
          id = resultSet.getInt("id"),
          covenants = BondCovenants(
            debtLimit = Option(resultSet.getBigDecimal("debt_limit")).map(BigDecimal(_)),
            payoutLimit = Option(resultSet.getBigDecimal("payout_limit")).map(BigDecimal(_)),
            noNewLoans = resultSet.getBoolean("no_new_loans")),
          firstCallCycle = Option(resultSet.getBigDecimal("first_call_cycle")).map(_.intValue),
          junior = resultSet.getBoolean("junior")
        )
      }
      resultSet.close()
      statement.close()
      bonds.toList
    } finally {
      connection.close()
    }
  }

  def updateLastPaymentCycle(bondId: Int, cycle: Int): Unit = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement(
        "UPDATE " + CORPORATE_BOND_TABLE + " SET last_payment_cycle = ? WHERE id = ?"
      )
      statement.setInt(1, cycle)
      statement.setInt(2, bondId)
      statement.executeUpdate()
      statement.close()
    } finally {
      connection.close()
    }
  }

  def updateAutoRenew(bondId: Int, enabled: Boolean): Unit = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement(
        "UPDATE " + CORPORATE_BOND_TABLE + " SET auto_renew = ? WHERE id = ?"
      )
      statement.setBoolean(1, enabled)
      statement.setInt(2, bondId)
      statement.executeUpdate()
      statement.close()
    } finally {
      connection.close()
    }
  }

  def delete(bondId: Int): Unit = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement("DELETE FROM " + CORPORATE_BOND_TABLE + " WHERE id = ?")
      statement.setInt(1, bondId)
      statement.executeUpdate()
      statement.close()
    } finally {
      connection.close()
    }
  }

  def deleteByAirline(airlineId: Int): Unit = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement("DELETE FROM " + CORPORATE_BOND_TABLE + " WHERE airline = ?")
      statement.setInt(1, airlineId)
      statement.executeUpdate()
      statement.close()
    } finally {
      connection.close()
    }
  }
}
