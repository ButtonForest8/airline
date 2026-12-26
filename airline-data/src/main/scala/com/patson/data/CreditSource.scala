package com.patson.data

import com.patson.data.Constants._
import com.patson.model._
import com.patson.model.bank._

import scala.collection.mutable.ListBuffer

object CreditSource {
  Meta.creditSchema
  private val WEEKS_PER_YEAR = 52
  /** results are annualized from this many weeks: long enough to smooth a bad month, short enough to follow a growing airline */
  private val INCOME_WEEKS = 26

  /** how lenders see the airline right now, from the same figures as its balance sheet and income statement */
  def loadStanding(airlineId: Int, cycle: Int): CreditStanding = {
    val loans = BankSource.loadLoansByAirline(airlineId).filter(_.remainingTerm(cycle) > 0)
    val bonds = BankSource.loadCorporateBondsByAirline(airlineId).filter(_.maturityCycle > cycle)
    val arrears = InsolvencySource.loadArrears(airlineId)
    val inProtection = InsolvencySource.isProtected(airlineId)
    val profile = loadProfile(airlineId, cycle, loans, bonds)
    CreditStanding(
      profile.copy(
        loans = profile.loans + arrears.map(_.amount).sum,
        inDefault = profile.inDefault || inProtection || arrears.exists(_.weeksOverdue(cycle) >= Insolvency.WEEKS_TO_DEFAULT)),
      loadCurrentRating(airlineId), loans, bonds, hasArrears = arrears.nonEmpty, inProtection = inProtection)
  }

  private def loadProfile(airlineId: Int, cycle: Int, loans: List[Loan], bonds: List[CorporateBond]): CreditProfile = {
    val leases = LeaseSource.loadByAirline(airlineId).values.filter(_.isCommenced(cycle)).toList
    val loanBalances = loans.map(loan => Math.max(0L, loan.remainingPrincipal(cycle)) -> (loan.annualRate + Covenants.stepUp(loan.failedTests)))
    val interest = loanBalances.map { case (balance, rate) => BigDecimal(balance) * rate }.sum +
      bonds.map(bond => BigDecimal(bond.principal) * bond.annualYield * (if (bond.junior) JuniorDebt.DEBT_SHARE else BigDecimal(1))).sum +
      leases.map(lease => BigDecimal(lease.liability) * lease.discountRate).sum
    val pendingProceeds = bonds.filter(_.settlementCycle > cycle).map(bond => bond.principal - bond.underwritingFee).sum

    val months = trailingMonths(IncomeSource.loadIncomesByAirline(airlineId, cycle - INCOME_WEEKS - 4, cycle, Period.MONTHLY))
    val weeks = months.map(weeksCovered).sum
    def annualized(amount: AirlineIncome => Long): Long =
      if (weeks == 0) 0L else (BigDecimal(months.map(amount).sum) * WEEKS_PER_YEAR / weeks).toLong

    CreditProfile(
      cycle = cycle,
      cash = AirlineSource.loadAirlineById(airlineId, false).map(_.getBalance()).getOrElse(0L) + pendingProceeds,
      collateral = Bank.getAssets(airlineId),
      leasedAssets = leases.map(_.rouAsset).sum,
      loans = loanBalances.map(_._1).sum,
      bonds = bonds.filterNot(_.junior).map(_.principal).sum,
      leases = leases.map(_.liability).sum,
      annualRevenue = annualized(_.operatingRevenue),
      annualOperatingProfit = annualized(_.recurringOperatingProfit),
      annualEbitdar = annualized(_.ebitdar),
      annualInterest = interest.toLong,
      trackRecordWeeks = weeks,
      inDefault = loans.exists(_.failedTests >= Covenants.FAILED_TESTS_TO_DEFAULT),
      juniorBonds = bonds.filter(_.junior).map(_.principal).sum
    )
  }

  /** a monthly record is kept under its latest week, and months start on multiples of 4 */
  private def weeksCovered(month: AirlineIncome): Int = month.cycle % 4 + 1

  /** the latest months in which the airline was flying, up to half a year */
  private def trailingMonths(months: List[AirlineIncome]): List[AirlineIncome] = {
    val flying = months.filter(_.operatingRevenue > 0).sortBy(-_.cycle)
    val weeksBefore = flying.scanLeft(0)(_ + weeksCovered(_))
    flying.zip(weeksBefore).takeWhile(_._2 < INCOME_WEEKS).map(_._1)
  }

  def loadCurrentRating(airlineId: Int): Option[CreditRating] = loadRatingActions(airlineId).headOption.map(_.rating)

  /** latest first */
  def loadRatingActions(airlineId: Int): List[RatingAction] = loadRatingActionsBy("airline", airlineId)

  /** of all airlines */
  def loadRatingActionsByCycle(cycle: Int): List[RatingAction] = loadRatingActionsBy("cycle", cycle)

  private def loadRatingActionsBy(column: String, value: Int): List[RatingAction] = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement(s"SELECT * FROM $CREDIT_RATING_ACTION_TABLE WHERE $column = ? ORDER BY cycle DESC")
      statement.setInt(1, value)
      val resultSet = statement.executeQuery()
      val actions = ListBuffer[RatingAction]()
      while (resultSet.next()) {
        CreditRating.find(resultSet.getString("rating")).foreach { rating =>
          actions += RatingAction(resultSet.getInt("airline"), resultSet.getInt("cycle"), rating,
            Option(resultSet.getString("previous_rating")).flatMap(CreditRating.find), resultSet.getDouble("score"))
        }
      }
      statement.close()
      actions.toList
    } finally {
      connection.close()
    }
  }

  def saveRatingAction(action: RatingAction): Unit = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement("REPLACE INTO " + CREDIT_RATING_ACTION_TABLE + "(airline, cycle, rating, previous_rating, score) VALUES(?,?,?,?,?)")
      statement.setInt(1, action.airlineId)
      statement.setInt(2, action.cycle)
      statement.setString(3, action.rating.label)
      statement.setString(4, action.previous.map(_.label).orNull)
      statement.setDouble(5, action.score)
      statement.executeUpdate()
      statement.close()
    } finally {
      connection.close()
    }
  }

  def deleteByAirline(airlineId: Int): Unit = {
    val connection = Meta.getConnection()
    try {
      val statement = connection.prepareStatement("DELETE FROM " + CREDIT_RATING_ACTION_TABLE + " WHERE airline = ?")
      statement.setInt(1, airlineId)
      statement.executeUpdate()
      statement.close()
    } finally {
      connection.close()
    }
  }
}
