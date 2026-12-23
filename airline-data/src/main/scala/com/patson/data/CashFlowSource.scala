package com.patson.data
import com.patson.data.Constants._
import scala.collection.mutable.ListBuffer
import scala.collection.mutable.Set
import java.sql.DriverManager
import com.patson.model.airplane.Airplane
import java.sql.PreparedStatement
import com.patson.model._
import java.sql.Statement
import scala.collection.mutable.HashSet
import java.sql.Connection
import scala.collection.mutable.HashMap
import com.patson.MainSimulation
 


object CashFlowSource {
  Meta.leaseSchema

  def saveCashFlows(cashFlows: List[AirlineCashFlow]) = {
     //open the hsqldb
    val connection = Meta.getConnection()
    val cashFlowPreparedStatement = connection.prepareStatement("REPLACE INTO " + CASH_FLOW_TABLE + "(airline, cash_flow, operation, loan_interest, loan_principle, base_construction, buy_airplane, sell_airplane, create_link, facility_construction, oil_contract, asset_transactions, bond_financing, equity_financing, loan_financing, period, cycle, income_tax, lease_principal, lease_interest, lease_deposit) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")
    
    try {
      connection.setAutoCommit(false)
      cashFlows.foreach { cashFlow =>
          val period = cashFlow.period
          cashFlowPreparedStatement.setInt(1, cashFlow.airlineId)
          cashFlowPreparedStatement.setLong(2, cashFlow.cashFlow)
          cashFlowPreparedStatement.setLong(3, cashFlow.operation)
          cashFlowPreparedStatement.setLong(4, cashFlow.loanInterest)
          cashFlowPreparedStatement.setLong(5, cashFlow.loanPrincipal)
          cashFlowPreparedStatement.setLong(6, cashFlow.baseConstruction)
          cashFlowPreparedStatement.setLong(7, cashFlow.buyAirplane)
          cashFlowPreparedStatement.setLong(8, cashFlow.sellAirplane)
          cashFlowPreparedStatement.setLong(9, cashFlow.createLink)
          cashFlowPreparedStatement.setLong(10, cashFlow.facilityConstruction)
          cashFlowPreparedStatement.setLong(11, cashFlow.oilContract)
          cashFlowPreparedStatement.setLong(12, cashFlow.assetTransactions)
          cashFlowPreparedStatement.setLong(13, cashFlow.bondFinancing)
          cashFlowPreparedStatement.setLong(14, cashFlow.equityFinancing)
          cashFlowPreparedStatement.setLong(15, cashFlow.loanFinancing)
          cashFlowPreparedStatement.setInt(16, period.id)
          cashFlowPreparedStatement.setInt(17, cashFlow.cycle)
          cashFlowPreparedStatement.setLong(18, cashFlow.incomeTax)
          cashFlowPreparedStatement.setLong(19, cashFlow.leasePrincipal)
          cashFlowPreparedStatement.setLong(20, cashFlow.leaseInterest)
          cashFlowPreparedStatement.setLong(21, cashFlow.leaseDeposit)
          cashFlowPreparedStatement.addBatch()
      }
      
      cashFlowPreparedStatement.executeBatch()
      cashFlowPreparedStatement.close()
      connection.commit
    } finally {
      connection.close()
    }
  }
  
  def deleteCashFlows(cycle : Int, period : Period.Value) = {
    val connection = Meta.getConnection()
    try {
      connection.setAutoCommit(false)
      var deleteStatement = connection.prepareStatement("DELETE FROM " + CASH_FLOW_TABLE + " WHERE cycle = ? AND period = ?")
      deleteStatement.setInt(1, cycle)
      deleteStatement.setInt(2, period.id)
      deleteStatement.executeUpdate()

      deleteStatement.close()
      connection.commit
    } finally {
      connection.close()
    }
  }
  
  
  def deleteCashFlowsBefore(cycleAndBefore : Int, period : Period.Value) = {
    val connection = Meta.getConnection()
    try {
      connection.setAutoCommit(false)
      var deleteStatement = connection.prepareStatement("DELETE FROM " + CASH_FLOW_TABLE + " WHERE cycle <= ? AND period = ?")
      deleteStatement.setInt(1, cycleAndBefore)
      deleteStatement.setInt(2, period.id)
      deleteStatement.executeUpdate()

      deleteStatement.close()
      connection.commit
    } finally {
      connection.close()
    }
  }
  
  def deleteByAirline(airlineId : Int) : Unit = {
    val connection = Meta.getConnection()
    try {
      List(CASH_FLOW_TABLE).foreach { table =>
        val statement = connection.prepareStatement("DELETE FROM " + table + " WHERE airline = ?")
        statement.setInt(1, airlineId)
        statement.executeUpdate()
        statement.close()
      }
    } finally {
      connection.close()
    }
  }

  def loadCashFlowByAirline(airlineId : Int, cycle: Int, period : Period.Value) : Option[AirlineCashFlow] = {
    val cashFlows = loadCashFlowByCriteria(List(("airline", airlineId), ("cycle", cycle), ("period", period.id)))
    if (cashFlows.length > 0) {
      Some(cashFlows(0)) 
    } else {
      None
    }
  }
  
  def loadCashFlowsByAirline(airlineId : Int) : List[AirlineCashFlow] = {
    loadCashFlowByCriteria(List(("airline", airlineId)))
  }
  
  
  def loadCashFlowByCriteria(criteria : List[(String, Any)]) = {
    val connection = Meta.getConnection()
    val cashFlows = ListBuffer[AirlineCashFlow]()  
    try {
      val cashFlowStatement = getCashFlowStatement(connection, criteria)
      val resultSet = cashFlowStatement.executeQuery()
      
      while (resultSet.next()) {
          val airlineId = resultSet.getInt("i.airline")
          val cashFlow = resultSet.getLong("i.cash_flow")
          val operation = resultSet.getLong("i.operation") 
          val loanInterest = resultSet.getLong("i.loan_interest")
          val loanPrincipal = resultSet.getLong("i.loan_principle")
          val baseConstruction = resultSet.getLong("i.base_construction")
          val buyAirplane = resultSet.getLong("i.buy_airplane")
          val sellAirplane = resultSet.getLong("i.sell_airplane")
          val createLink= resultSet.getLong("i.create_link")
          val facilityConstruction = resultSet.getLong("i.facility_construction")
          val oilContract = resultSet.getLong("i.oil_contract")
          val assetTransactions = resultSet.getLong("i.asset_transactions")
          val bondFinancing = resultSet.getLong("i.bond_financing")
          val equityFinancing = resultSet.getLong("i.equity_financing")
          val loanFinancing = resultSet.getLong("i.loan_financing")
          val period = Period(resultSet.getInt("i.period"))
          val cycle = resultSet.getInt("i.cycle")
           
          cashFlows += AirlineCashFlow(
            airlineId,
            cashFlow,
            operation,
            loanInterest,
            loanPrincipal,
            baseConstruction,
            buyAirplane,
            sellAirplane,
            createLink,
            facilityConstruction,
            oilContract,
            assetTransactions,
            period,
            cycle,
            bondFinancing,
            equityFinancing,
            loanFinancing,
            resultSet.getLong("i.income_tax"),
            resultSet.getLong("i.lease_principal"),
            resultSet.getLong("i.lease_interest"),
            resultSet.getLong("i.lease_deposit")
          )
      }
       
       cashFlows.toList
    } finally {
      connection.close()
    }
  }
  
  def getCashFlowStatement(connection: Connection, criteria : List[(String, Any)]) = {
    val queryString = new StringBuilder("SELECT i.* FROM " + CASH_FLOW_TABLE + " i")
    
    if (!criteria.isEmpty) {
      queryString.append(" WHERE ")
      for (i <- 0 until criteria.size - 1) {
          queryString.append(criteria(i)._1 + " = ? AND ")
        }
        queryString.append(criteria.last._1 + " = ?")
    }
    
      
    val preparedStatement = connection.prepareStatement(queryString.toString())
    
    for (i <- 0 until criteria.size) {
        preparedStatement.setObject(i + 1, criteria(i)._2)
    }
    preparedStatement
  }
}