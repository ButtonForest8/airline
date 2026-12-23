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
 


object IncomeSource {
  Meta.leaseSchema
  val FULL_LOAD = Map(DetailType.AIRLINE -> true, DetailType.AIRPORT -> true, DetailType.AIRPLANE -> true)
  val SIMPLE_LOAD = Map(DetailType.AIRLINE -> false, DetailType.AIRPORT -> false, DetailType.AIRPLANE -> false)
  val ID_LOAD : Map[DetailType.Type, Boolean] = Map.empty

//  case class AirlineTransaction(airlineId : Int, transactionType : TransactionType.Value, amount : Long)
//case class AirlineBalanceData(profit : Long, revenue: Long, expense: Long, links : LinksBalanceData, transactions : TransactionsBalance, others : OthersBalance)
//case class LinksBalanceData(profit : Long, revenue : Long, expense : Long, airportFee : Long, fuelCost : Long, crewCost : Long, depreciation : Long, inflightCost : Long, maintenanceCost: Long)
//case class TransactionsBalance(profit : Long, revenue: Long, expense: Long, transactionSummary : Map[TransactionType.Value, Long])
//case class OthersBalance(profit : Long, revenue: Long, expense: Long, othersSummary : Map[OtherBalanceItemType.Value, Long])
  
  def saveIncomes(incomes: List[AirlineIncome]) = {
     //open the hsqldb
    val connection = Meta.getConnection()
    val incomePreparedStatement = connection.prepareStatement("REPLACE INTO " + INCOME_TABLE + "(airline, profit, revenue, expense, period, cycle, income_tax, loss_carryforward) VALUES(?,?,?,?,?,?,?,?)")
    val linksPreparedStatement = connection.prepareStatement("REPLACE INTO " + LINKS_INCOME_TABLE + "(airline, profit, revenue, expense, ticket_revenue, airport_fee, fuel_cost, crew_cost, inflight_cost, delay_compensation, maintenance_cost, lounge_cost, depreciation, period, cycle) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")
    val transactionsPreparedStatement = connection.prepareStatement("REPLACE INTO " + TRANSACTIONS_INCOME_TABLE + "(airline, profit, revenue, expense, capital_gain, create_link, fuel_hedge_cost, period, cycle) VALUES(?,?,?,?,?,?,?,?,?)")
    val othersPreparedStatement = connection.prepareStatement("REPLACE INTO " + OTHERS_INCOME_TABLE + "(airline, profit, revenue, expense, loan_interest, base_upkeep, service_investment, advertisement, lounge_upkeep, lounge_cost, lounge_income, asset_expense, asset_revenue, fuel_profit, depreciation, overtime_compensation, period, cycle, lease_interest, lease_depreciation, lease_rent) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")
    
    try {
      connection.setAutoCommit(false)
      incomes.foreach { income =>
          val period = income.period
          incomePreparedStatement.setInt(1, income.airlineId)
          incomePreparedStatement.setLong(2, income.profit)
          incomePreparedStatement.setLong(3, income.revenue)
          incomePreparedStatement.setLong(4, income.expense)
          incomePreparedStatement.setInt(5, period.id)
          incomePreparedStatement.setInt(6, income.cycle)
          incomePreparedStatement.setLong(7, income.incomeTax)
          incomePreparedStatement.setLong(8, income.lossCarryforward)
          incomePreparedStatement.addBatch()
          
          linksPreparedStatement.setInt(1, income.airlineId)
          linksPreparedStatement.setLong(2, income.links.profit)
          linksPreparedStatement.setLong(3, income.links.revenue)
          linksPreparedStatement.setLong(4, income.links.expense)
          linksPreparedStatement.setLong(5, income.links.ticketRevenue)
          linksPreparedStatement.setLong(6, income.links.airportFee)
          linksPreparedStatement.setLong(7, income.links.fuelCost)
          linksPreparedStatement.setLong(8, income.links.crewCost)
          linksPreparedStatement.setLong(9, income.links.inflightCost)
          linksPreparedStatement.setLong(10, income.links.delayCompensation)
          linksPreparedStatement.setLong(11, income.links.maintenanceCost)
          linksPreparedStatement.setLong(12, income.links.loungeCost)
          linksPreparedStatement.setLong(13, income.links.depreciation)
          linksPreparedStatement.setInt(14, period.id)
          linksPreparedStatement.setInt(15, income.cycle)
          linksPreparedStatement.addBatch()
          
          
          transactionsPreparedStatement.setInt(1, income.airlineId)
          transactionsPreparedStatement.setLong(2, income.transactions.profit)
          transactionsPreparedStatement.setLong(3, income.transactions.revenue)
          transactionsPreparedStatement.setLong(4, income.transactions.expense)
          transactionsPreparedStatement.setLong(5, income.transactions.capitalGain)
          transactionsPreparedStatement.setLong(6, income.transactions.createLink)
          transactionsPreparedStatement.setLong(7, income.transactions.fuelHedgeCost)
          transactionsPreparedStatement.setInt(8, period.id)
          transactionsPreparedStatement.setInt(9, income.cycle)
          transactionsPreparedStatement.addBatch()
          
          
          
          othersPreparedStatement.setInt(1, income.airlineId)
          othersPreparedStatement.setLong(2, income.others.profit)
          othersPreparedStatement.setLong(3, income.others.revenue)
          othersPreparedStatement.setLong(4, income.others.expense)
          othersPreparedStatement.setLong(5, income.others.loanInterest)
          othersPreparedStatement.setLong(6, income.others.baseUpkeep)
          othersPreparedStatement.setLong(7, income.others.serviceInvestment)
          othersPreparedStatement.setLong(8, income.others.advertisement)
          othersPreparedStatement.setLong(9, income.others.loungeUpkeep)
          othersPreparedStatement.setLong(10, income.others.loungeCost)
          othersPreparedStatement.setLong(11, income.others.loungeIncome)
          othersPreparedStatement.setLong(12, income.others.assetExpense)
          othersPreparedStatement.setLong(13, income.others.assetRevenue)
          othersPreparedStatement.setLong(14, income.others.fuelProfit)
          othersPreparedStatement.setLong(15, income.others.depreciation)
          othersPreparedStatement.setLong(16, income.others.overtimeCompensation)
          othersPreparedStatement.setInt(17, period.id)
          othersPreparedStatement.setInt(18, income.cycle)
          othersPreparedStatement.setLong(19, income.others.leaseInterest)
          othersPreparedStatement.setLong(20, income.others.leaseDepreciation)
          othersPreparedStatement.setLong(21, income.others.leaseRent)
          othersPreparedStatement.addBatch()
          
          
      }
      
      incomePreparedStatement.executeBatch()
      incomePreparedStatement.close()
      linksPreparedStatement.executeBatch()
      linksPreparedStatement.close()
      transactionsPreparedStatement.executeBatch()
      transactionsPreparedStatement.close()
      othersPreparedStatement.executeBatch()
      othersPreparedStatement.close()
      connection.commit
    } finally {
      connection.close()
    }
  }
  
  def deleteIncomes(cycle : Int, period : Period.Value) = {
    val connection = Meta.getConnection()
    try {
      connection.setAutoCommit(false)
      var deleteStatement = connection.prepareStatement("DELETE FROM " + INCOME_TABLE + " WHERE cycle = ? AND period = ?")
      deleteStatement.setInt(1, cycle)
      deleteStatement.setInt(2, period.id)
      deleteStatement.executeUpdate()
      
      deleteStatement = connection.prepareStatement("DELETE FROM " + LINKS_INCOME_TABLE + " WHERE cycle = ? AND period = ?")
      deleteStatement.setInt(1, cycle)
      deleteStatement.setInt(2, period.id)
      deleteStatement.executeUpdate()
      
      deleteStatement = connection.prepareStatement("DELETE FROM " + TRANSACTIONS_INCOME_TABLE + " WHERE cycle = ? AND period = ?")
      deleteStatement.setInt(1, cycle)
      deleteStatement.setInt(2, period.id)
      deleteStatement.executeUpdate()
      
      deleteStatement = connection.prepareStatement("DELETE FROM " + OTHERS_INCOME_TABLE + " WHERE cycle = ? AND period = ?")
      deleteStatement.setInt(1, cycle)
      deleteStatement.setInt(2, period.id)
      deleteStatement.executeUpdate()

      deleteStatement.close()
      connection.commit
    } finally {
      connection.close()
    }
  }
  
  
  def deleteIncomesBefore(cycleAndBefore : Int, period : Period.Value) = {
    val connection = Meta.getConnection()
    try {
      connection.setAutoCommit(false)
      var deleteStatement = connection.prepareStatement("DELETE FROM " + INCOME_TABLE + " WHERE cycle <= ? AND period = ?")
      deleteStatement.setInt(1, cycleAndBefore)
      deleteStatement.setInt(2, period.id)
      deleteStatement.executeUpdate()
      
      deleteStatement = connection.prepareStatement("DELETE FROM " + LINKS_INCOME_TABLE + " WHERE cycle <= ? AND period = ?")
      deleteStatement.setInt(1, cycleAndBefore)
      deleteStatement.setInt(2, period.id)
      deleteStatement.executeUpdate()
      
      deleteStatement = connection.prepareStatement("DELETE FROM " + TRANSACTIONS_INCOME_TABLE + " WHERE cycle <= ? AND period = ?")
      deleteStatement.setInt(1, cycleAndBefore)
      deleteStatement.setInt(2, period.id)
      deleteStatement.executeUpdate()
      
      deleteStatement = connection.prepareStatement("DELETE FROM " + OTHERS_INCOME_TABLE + " WHERE cycle <= ? AND period = ?")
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
      List(INCOME_TABLE, LINKS_INCOME_TABLE, TRANSACTIONS_INCOME_TABLE, OTHERS_INCOME_TABLE).foreach { table =>
        val statement = connection.prepareStatement("DELETE FROM " + table + " WHERE airline = ?")
        statement.setInt(1, airlineId)
        statement.executeUpdate()
        statement.close()
      }
    } finally {
      connection.close()
    }
  }

  def loadIncomeByAirline(airlineId : Int, cycle: Int, period : Period.Value) : Option[AirlineIncome] = {
    val incomes = loadIncomeByCriteria(List(("airline", airlineId), ("cycle", cycle), ("period", period.id)))
    if (incomes.length > 0) {
      Some(incomes(0)) 
    } else {
      None
    }
  }
  
  def loadIncomesByAirline(airlineId : Int) : List[AirlineIncome] = {
    loadIncomeByCriteria(List(("airline", airlineId)))
  }

  def loadIncomesByAirline(airlineId: Int, firstCycle: Int, lastCycleExclusive: Int, period: Period.Value): List[AirlineIncome] = {
    loadIncomeByCriteria(
      List(("airline", airlineId), ("period", period.id)),
      Some(firstCycle -> lastCycleExclusive)
    )
  }
  
  
  def loadIncomeByCriteria(criteria : List[(String, Any)], cycleRange: Option[(Int, Int)] = None) = {
    val connection = Meta.getConnection()
    val incomes = ListBuffer[AirlineIncome]()  
    try {
      val incomeStatement = getIncomeStatement(connection, criteria, cycleRange)
      val resultSet = incomeStatement.executeQuery()
      
      while (resultSet.next()) {
          val airlineId = resultSet.getInt("i.airline")
          val totalProfit = resultSet.getLong("i.profit")
          val totalRevenue = resultSet.getLong("i.revenue") 
          val totalExpense = resultSet.getLong("i.expense")
          val period = Period(resultSet.getInt("i.period"))
          val cycle = resultSet.getInt("i.cycle")
           
          //should need that many queries...
          val linksBalance = LinksIncome(airlineId = resultSet.getInt("l.airline"),
                         profit = resultSet.getLong("l.profit"),
                         revenue = resultSet.getLong("l.revenue"), 
                         expense = resultSet.getLong("l.expense"), 
                         ticketRevenue = resultSet.getLong("l.ticket_revenue"), 
                         airportFee = resultSet.getLong("l.airport_fee"), 
                         fuelCost = resultSet.getLong("l.fuel_cost"), 
                         crewCost = resultSet.getLong("l.crew_cost"), 
                         inflightCost = resultSet.getLong("l.inflight_cost"),
                         delayCompensation = resultSet.getLong("l.delay_compensation"),
                         maintenanceCost= resultSet.getLong("l.maintenance_cost"),
                         loungeCost= resultSet.getLong("l.lounge_cost"),
                         depreciation = resultSet.getLong("l.depreciation"),
                         period = Period(resultSet.getInt("l.period")),
                         cycle = resultSet.getInt("l.cycle"))
                         
            
          val transactionsBalance = TransactionsIncome(airlineId,
                         profit = resultSet.getLong("t.profit"),
                         revenue = resultSet.getLong("t.revenue"), 
                         expense = resultSet.getLong("t.expense"), 
                         capitalGain = resultSet.getLong("t.capital_gain"), 
                         createLink = resultSet.getLong("t.create_link"), 
                         period = Period(resultSet.getInt("t.period")),
                         cycle = resultSet.getInt("t.cycle"),
                         fuelHedgeCost = resultSet.getLong("t.fuel_hedge_cost"))
              
          
          val othersBalance = OthersIncome(airlineId,
                         profit = resultSet.getLong("o.profit"),
                         revenue = resultSet.getLong("o.revenue"), 
                         expense = resultSet.getLong("o.expense"), 
                         loanInterest = resultSet.getLong("o.loan_interest"), 
                         baseUpkeep = resultSet.getLong("o.base_upkeep"),
                         overtimeCompensation = resultSet.getLong("o.overtime_compensation"),
                         serviceInvestment = resultSet.getLong("o.service_investment"), 
                         advertisement = resultSet.getLong("o.advertisement"),
                         loungeUpkeep = resultSet.getLong("o.lounge_upkeep"),
                         loungeCost = resultSet.getLong("o.lounge_cost"),
                         loungeIncome = resultSet.getLong("o.lounge_income"),
                         assetExpense = resultSet.getLong("o.asset_expense"),
                         assetRevenue = resultSet.getLong("o.asset_revenue"),
                         fuelProfit = resultSet.getLong("o.fuel_profit"),
                         depreciation = resultSet.getLong("o.depreciation"),
                         period = Period(resultSet.getInt("o.period")),
                         cycle = resultSet.getInt("o.cycle"),
                         leaseInterest = resultSet.getLong("o.lease_interest"),
                         leaseDepreciation = resultSet.getLong("o.lease_depreciation"),
                         leaseRent = resultSet.getLong("o.lease_rent"))
          
          incomes += AirlineIncome(airlineId, totalProfit, totalRevenue, totalExpense, linksBalance, transactionsBalance, othersBalance, period, cycle,
            incomeTax = resultSet.getLong("i.income_tax"),
            lossCarryforward = resultSet.getLong("i.loss_carryforward"))
      }
       
       incomes.toList
    } finally {
      connection.close()
    }
  }
  
  def getIncomeStatement(connection: Connection, criteria : List[(String, Any)], cycleRange: Option[(Int, Int)] = None) = {
    val queryString = new StringBuilder("SELECT i.*, l.*, t.*, o.* FROM " + INCOME_TABLE + " i")
      
    val onClause = new StringBuilder()
    if (!criteria.isEmpty) {
      for (i <- 0 until criteria.size) {
        onClause.append("i." + criteria(i)._1 + " = ? AND ")
      }
    }
    if (cycleRange.isDefined) {
      onClause.append("i.cycle >= ? AND i.cycle < ? AND ")
    }
    
    queryString.append(" JOIN " + LINKS_INCOME_TABLE + " l ON " + onClause + " i.airline = l.airline AND i.period = l.period AND i.cycle = l.cycle" +
                       " JOIN " + TRANSACTIONS_INCOME_TABLE + " t ON i.airline = t.airline AND i.period = t.period AND i.cycle = t.cycle" +
                       " JOIN " + OTHERS_INCOME_TABLE + " o ON i.airline = o.airline AND i.period = o.period AND i.cycle = o.cycle")
                       
    val preparedStatement = connection.prepareStatement(queryString.toString())
    
    for (i <- 0 until criteria.size) {
        preparedStatement.setObject(i + 1, criteria(i)._2)
    }
    cycleRange.foreach { case (firstCycle, lastCycleExclusive) =>
      preparedStatement.setInt(criteria.size + 1, firstCycle)
      preparedStatement.setInt(criteria.size + 2, lastCycleExclusive)
    }
    preparedStatement
  }
  
  object DetailType extends Enumeration {
    type Type = Value
    val AIRPORT, AIRLINE, AIRPLANE = Value
  }
}