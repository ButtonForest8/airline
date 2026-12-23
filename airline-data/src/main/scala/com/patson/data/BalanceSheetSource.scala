package com.patson.data

import com.patson.data.Constants._
import com.patson.model._

import scala.collection.mutable.ListBuffer

object BalanceSheetSource {
  Meta.leaseSchema
  Meta.insolvencySchema
  private val WEEKS_PER_YEAR = 52
  val RETAINED_WEEKS = 10 * WEEKS_PER_YEAR

  /** Builds the balance sheet from the current state of the airline, as at the given cycle */
  def build(airlineId: Int, cycle: Int): BalanceSheet = {
    val airline = AirlineSource.loadAirlineById(airlineId, true)
    val taxRate = airline.map(CountryTaxRate.forAirline).getOrElse(CountryTaxRate.DEFAULT_RATE)
    val lossCarryforward = TaxSource.loadAllTaxAccounts().get(airlineId).map(_.projectedLossCarryforward).getOrElse(0L)

    val loans = BankSource.loadLoansByAirline(airlineId).filter(_.remainingTerm(cycle) > 0)
    val loanBalances = loans.map { loan =>
      val outstanding = Math.max(0L, loan.remainingPrincipal(cycle))
      val dueAfterOneYear =
        if (loan.remainingTerm(cycle) <= WEEKS_PER_YEAR) 0L
        else Math.min(outstanding, Math.max(0L, loan.remainingPrincipal(cycle + WEEKS_PER_YEAR)))
      (outstanding - dueAfterOneYear, dueAfterOneYear)
    }

    val (maturingBonds, laterBonds) = BankSource.loadCorporateBondsByAirline(airlineId)
      .filter(_.maturityCycle > cycle)
      .partition(_.maturityCycle - cycle <= WEEKS_PER_YEAR)

    val fuelSpot = OilSource.loadJetFuelSpot(cycle).orElse(OilSource.loadJetFuelSpot(cycle - 1))
    val swapValues = fuelSpot.toList.flatMap { spot =>
      OilSource.loadOilContractsByAirline(airlineId).map(BalanceSheet.swapFairValue(_, spot, cycle))
    }

    val equityCash = EquityMarketSource.loadCashByActionType(airlineId)
    def equityAmount(actionType: String) = equityCash.getOrElse(actionType, 0L)

    val leases = LeaseSource.loadByAirline(airlineId).values.toList
    val commencedLeases = leases.filter(_.isCommenced(cycle))
    val currentLeaseLiabilities = commencedLeases.map(_.currentLiability).sum

    BalanceSheet(
      airlineId = airlineId,
      cycle = cycle,
      cash = airline.map(_.getBalance()).getOrElse(0L),
      aircraft = AirplaneSource.loadAirplanesByOwner(airlineId).map(_.carryingValue).sum,
      bases = AirlineSource.loadAirlineBasesByAirline(airlineId).map(_.getValue).sum,
      lounges = AirlineSource.loadLoungesByAirline(airlineId).map(_.getValue).sum,
      airportAssets = AirportAssetSource.loadAirportAssetsByAirline(airlineId).map(_.value).sum,
      deferredTaxAsset = (BigDecimal(lossCarryforward) * taxRate).setScale(0, BigDecimal.RoundingMode.HALF_UP).toLong,
      hedgeAsset = swapValues.filter(_ > 0).sum,
      currentLoans = loanBalances.map(_._1).sum,
      longTermLoans = loanBalances.map(_._2).sum,
      currentBonds = maturingBonds.map(_.carryingAmount(cycle)).sum,
      longTermBonds = laterBonds.map(_.carryingAmount(cycle)).sum,
      hedgeLiability = -swapValues.filter(_ < 0).sum,
      shareCapital = equityAmount("IPO") + equityAmount("SEASONED_EQUITY"),
      treasuryStock = equityAmount("SHARE_BUYBACK"),
      dividends = equityAmount("DIVIDEND"),
      rightOfUseAssets = commencedLeases.map(_.rouAsset).sum,
      leaseDeposits = leases.map(_.deposit).sum, //paid at signing, so held from then on
      currentLeaseLiabilities = currentLeaseLiabilities,
      longTermLeaseLiabilities = commencedLeases.map(_.liability).sum - currentLeaseLiabilities,
      overduePayments = InsolvencySource.loadArrears(airlineId).map(_.amount).sum
    )
  }

  private val COLUMNS = List("airline", "cycle", "cash", "aircraft", "bases", "lounges", "airport_assets", "deferred_tax_asset", "hedge_asset",
    "current_loans", "long_term_loans", "current_bonds", "long_term_bonds", "hedge_liability", "share_capital", "treasury_stock", "dividends",
    "right_of_use_assets", "lease_deposits", "current_lease_liabilities", "long_term_lease_liabilities", "overdue_payments")

  /** Saves the snapshots and drops those older than the retention window */
  def save(balanceSheets: List[BalanceSheet], currentCycle: Int): Unit = {
    val connection = Meta.getConnection()
    try {
      connection.setAutoCommit(false)
      val statement = connection.prepareStatement("REPLACE INTO " + AIRLINE_BALANCE_SHEET_TABLE +
        COLUMNS.mkString("(", ", ", ")") + " VALUES" + COLUMNS.map(_ => "?").mkString("(", ",", ")"))
      balanceSheets.foreach { sheet =>
        statement.setInt(1, sheet.airlineId)
        statement.setInt(2, sheet.cycle)
        val amounts = List(sheet.cash, sheet.aircraft, sheet.bases, sheet.lounges, sheet.airportAssets, sheet.deferredTaxAsset, sheet.hedgeAsset,
          sheet.currentLoans, sheet.longTermLoans, sheet.currentBonds, sheet.longTermBonds, sheet.hedgeLiability, sheet.shareCapital, sheet.treasuryStock, sheet.dividends,
          sheet.rightOfUseAssets, sheet.leaseDeposits, sheet.currentLeaseLiabilities, sheet.longTermLeaseLiabilities, sheet.overduePayments)
        amounts.zipWithIndex.foreach { case (amount, index) => statement.setLong(index + 3, amount) }
        statement.addBatch()
      }
      statement.executeBatch()
      statement.close()

      val purge = connection.prepareStatement("DELETE FROM " + AIRLINE_BALANCE_SHEET_TABLE + " WHERE cycle <= ?")
      purge.setInt(1, currentCycle - RETAINED_WEEKS)
      purge.executeUpdate()
      purge.close()
      connection.commit()
    } finally {
      connection.close()
    }
  }

  def loadByAirline(airlineId: Int): List[BalanceSheet] = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement("SELECT * FROM " + AIRLINE_BALANCE_SHEET_TABLE + " WHERE airline = ? ORDER BY cycle")
      statement.setInt(1, airlineId)
      val resultSet = statement.executeQuery()
      val sheets = ListBuffer[BalanceSheet]()
      while (resultSet.next()) {
        def amount(column: String) = resultSet.getLong(column)
        sheets += BalanceSheet(airlineId, resultSet.getInt("cycle"), amount("cash"), amount("aircraft"), amount("bases"), amount("lounges"),
          amount("airport_assets"), amount("deferred_tax_asset"), amount("hedge_asset"), amount("current_loans"), amount("long_term_loans"),
          amount("current_bonds"), amount("long_term_bonds"), amount("hedge_liability"), amount("share_capital"), amount("treasury_stock"), amount("dividends"),
          amount("right_of_use_assets"), amount("lease_deposits"), amount("current_lease_liabilities"), amount("long_term_lease_liabilities"), amount("overdue_payments"))
      }
      statement.close()
      sheets.toList
    } finally {
      connection.close()
    }
  }

  def deleteByAirline(airlineId: Int): Unit = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement("DELETE FROM " + AIRLINE_BALANCE_SHEET_TABLE + " WHERE airline = ?")
      statement.setInt(1, airlineId)
      statement.executeUpdate()
      statement.close()
    } finally {
      connection.close()
    }
  }
}
