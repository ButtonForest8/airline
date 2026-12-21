package com.patson.data

import com.patson.data.Constants._
import com.patson.model.TaxAccount

object TaxSource {
  def loadAllTaxAccounts(): Map[Int, TaxAccount] = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement("SELECT * FROM " + AIRLINE_TAX_TABLE)
      val resultSet = statement.executeQuery()
      val accounts = scala.collection.mutable.ListBuffer[TaxAccount]()
      while (resultSet.next()) {
        accounts += TaxAccount(
          airlineId = resultSet.getInt("airline"),
          lossCarryforward = resultSet.getLong("loss_carryforward"),
          yearTaxableIncome = resultSet.getLong("year_taxable_income"),
          yearTaxPaid = resultSet.getLong("year_tax_paid"),
          taxYear = resultSet.getInt("tax_year")
        )
      }
      statement.close()
      accounts.map(account => account.airlineId -> account).toMap
    } finally {
      connection.close()
    }
  }

  def saveTaxAccounts(accounts: List[TaxAccount]): Unit = {
    val connection = Meta.getConnection()
    try {
      connection.setAutoCommit(false)
      val statement = connection.prepareStatement("REPLACE INTO " + AIRLINE_TAX_TABLE + "(airline, loss_carryforward, year_taxable_income, year_tax_paid, tax_year) VALUES(?,?,?,?,?)")
      accounts.foreach { account =>
        statement.setInt(1, account.airlineId)
        statement.setLong(2, account.lossCarryforward)
        statement.setLong(3, account.yearTaxableIncome)
        statement.setLong(4, account.yearTaxPaid)
        statement.setInt(5, account.taxYear)
        statement.addBatch()
      }
      statement.executeBatch()
      statement.close()
      connection.commit()
    } finally {
      connection.close()
    }
  }

  def deleteByAirline(airlineId: Int): Unit = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement("DELETE FROM " + AIRLINE_TAX_TABLE + " WHERE airline = ?")
      statement.setInt(1, airlineId)
      statement.executeUpdate()
      statement.close()
    } finally {
      connection.close()
    }
  }
}
