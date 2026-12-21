package com.patson.model

import com.patson.data.{AirportAssetSource, BankSource}
import com.patson.data.IncomeSource
import com.patson.data.CycleSource
import com.patson.data.AirlineSource
import com.patson.data.AirplaneSource
import com.patson.data.LeaseSource
import com.patson.model.bank.{BondMarket, BondMarketSnapshot, BondOffer}

object Bank {
  //val LOAN_TERMS = Map(52 -> 0.25 , 2 * 52 -> 0.28, 3 *52 -> 0.32, 5 * 52 -> 0.35)
  val WEEKS_PER_YEAR = 52
  val LOAN_TERMS = List[Int](WEEKS_PER_YEAR, 2 * WEEKS_PER_YEAR, 3 * WEEKS_PER_YEAR, 4 * WEEKS_PER_YEAR, 5 * WEEKS_PER_YEAR)
  val MAX_LOANS = 10
  val MIN_LOAN_AMOUNT = 10000
  val MAX_LOAN_AMOUNT = 500000000 //500 million as max
  val LOAN_REAPPLY_MIN_INTERVAL = 13 //only every quarter
  val LOAN_BASE_SPREAD = BigDecimal(0.04)
  val BOND_MARKET_RATE_UNAVAILABLE = "The simulated SOFR market rate is not available yet"
  def getMaxLoan(airlineId : Int) : LoanReply = {
    val existingLoans = BankSource.loadLoansByAirline(airlineId)
    
    if (existingLoans.size >= MAX_LOANS) {
      return LoanReply(0, Some("Only up to " + MAX_LOANS + " loans are allowed"))
    }
    
    val currentCycle = CycleSource.loadCycle()
    
    existingLoans.sortBy(_.creationCycle).lastOption.foreach { previousLoan =>//check the last loan if there's one
      val weeksFromLastLoan = currentCycle - previousLoan.creationCycle
      if (weeksFromLastLoan < LOAN_REAPPLY_MIN_INTERVAL) {
        return LoanReply(0, Some("Can only apply next loan in " + (LOAN_REAPPLY_MIN_INTERVAL - weeksFromLastLoan) + " weeks"))
      }
    }
    
    //base on previous month
    val previousMonthCycle = currentCycle - currentCycle % 4 - 1
    
    val creditFromProfit : Option[Long] = IncomeSource.loadIncomeByAirline(airlineId, previousMonthCycle, Period.MONTHLY).map(_.operatingProfit * 13 * 2)
    
    val totalAssets = getAssets(airlineId)
    
    //offer 20% of the assets as credit
    val creditFromAssets = (totalAssets * 0.2).toLong
    
    val totalCredit = creditFromAssets + creditFromProfit.getOrElse(0L)
    
    //lessors' claims count against the airline's credit like any other debt
    val liability = existingLoans.map(_.remainingPayment(currentCycle)).sum + getLeaseLiability(airlineId, currentCycle)
    
    var availableLoanAmount = totalCredit - liability
    
    if (availableLoanAmount >= MAX_LOAN_AMOUNT) {
      availableLoanAmount = MAX_LOAN_AMOUNT
    }
    
    if (availableLoanAmount >= MIN_LOAN_AMOUNT) {
      return LoanReply(availableLoanAmount, None)
    } else {
      return LoanReply(0, Some("The bank does not want to provide you any loan at this moment. Try to improve your profit."))
    }
  }
 
  def getLoanOptions(principal : Long) : List[Loan] = {
    val currentCycle = CycleSource.loadCycle()
    BankSource.loadLoanInterestRateByCycle(currentCycle) match {
      case Some(currentRate) =>
        getLoanOptions(principal, currentRate.annualRate + LOAN_BASE_SPREAD, currentCycle)
      case None =>
        List.empty[Loan]
    }
  }

  def getLoanOptions(principal : Long, annualRate : BigDecimal, currentCycle : Int) = {
      val rateIncrementPerYear = 0.005 //0.5% more every extra year
      LOAN_TERMS.map { term =>
        //Payment = P x (r / n) x (1 + r / n)^n(t)] / ((1 + r / n)^n(t) - 1)
        val years = term / WEEKS_PER_YEAR
        val baseAnnualRate = annualRate
        val annualRateByTerm = baseAnnualRate + (years - 1) * rateIncrementPerYear
        Loan(airlineId = 0, principal = principal, annualRate = annualRateByTerm, creationCycle = currentCycle, lastPaymentCycle = currentCycle, term = term)
      }
  }
  
  def getAssets(airlineId : Int) : Long = {
    var totalAssets = 0L
    AirlineSource.loadAirlineBasesByAirline(airlineId).foreach { base =>
      totalAssets = totalAssets + base.getValue 
    }
    
    AirlineSource.loadLoungesByAirline(airlineId).foreach { lounge =>
      totalAssets = totalAssets + lounge.getValue 
    }
    
    AirplaneSource.loadAirplanesByOwner(airlineId).foreach { airplane =>
      totalAssets = totalAssets + airplane.carryingValue
    }

    AirportAssetSource.loadAirportAssetsByAirline(airlineId).foreach { asset =>
      totalAssets += asset.value
    }
    
    totalAssets
  }

  def getLeaseLiability(airlineId: Int, currentCycle: Int): Long =
    LeaseSource.loadByAirline(airlineId).values.filter(_.isCommenced(currentCycle)).map(_.liability).sum

  def getOutstandingDebt(airlineId: Int, currentCycle: Int): Long = {
    val loanPrincipal = BankSource.loadLoansByAirline(airlineId)
      .filter(_.remainingTerm(currentCycle) > 0)
      .map(loan => BigInt(Math.max(0L, loan.remainingPrincipal(currentCycle))))
      .foldLeft(BigInt(0))(_ + _)
    val bondPrincipal = BankSource.loadCorporateBondsByAirline(airlineId)
      .filter(_.maturityCycle > currentCycle)
      .map(bond => BigInt(Math.max(0L, bond.principal)))
      .foldLeft(BigInt(0))(_ + _)
    (loanPrincipal + bondPrincipal).min(BigInt(Long.MaxValue)).toLong
  }

  def getAnnualDebtCost(airlineId: Int, currentCycle: Int): Option[BigDecimal] = {
    val loans = BankSource.loadLoansByAirline(airlineId)
      .filter(_.remainingTerm(currentCycle) > 0)
      .map(loan => (BigDecimal(Math.max(0L, loan.remainingPrincipal(currentCycle))), loan.annualRate))
    val bonds = BankSource.loadCorporateBondsByAirline(airlineId)
      .filter(_.maturityCycle > currentCycle)
      .map(bond => (BigDecimal(Math.max(0L, bond.principal)), bond.annualYield))
    val debt = loans ++ bonds
    val totalPrincipal = debt.map(_._1).sum
    if (totalPrincipal <= 0) None
    else Some(debt.map { case (principal, rate) => principal * rate }.sum / totalPrincipal)
  }

  def getBondMarket(airlineId: Int, currentCycle: Int): Either[String, BondMarketSnapshot] = {
    BankSource.loadLoanInterestRateByCycle(currentCycle) match {
      case None => Left(BOND_MARKET_RATE_UNAVAILABLE)
      case Some(marketRate) =>
        val bonds = BankSource.loadCorporateBondsByAirline(airlineId)
        val activeBonds = bonds.filter(_.maturityCycle > currentCycle)
        val outstandingDebt = getOutstandingDebt(airlineId, currentCycle) + getLeaseLiability(airlineId, currentCycle)
        val balance = AirlineSource.loadAirlineById(airlineId, false).map(_.getBalance()).getOrElse(0L)
        val assetBase = Math.max(0L, getAssets(airlineId) + Math.max(0L, balance))
        val previousMonthCycle = currentCycle - currentCycle % 4 - 1
        val annualOperatingProfit = IncomeSource
          .loadIncomeByAirline(airlineId, previousMonthCycle, Period.MONTHLY)
          .map(_.operatingProfit * 13)
          .getOrElse(0L)
        val maxIssueAmount =
          if (activeBonds.size >= BondMarket.MAX_OUTSTANDING_BONDS) 0L
          else BondMarket.maxIssueAmount(assetBase, outstandingDebt, annualOperatingProfit)

        Right(BondMarketSnapshot(
          cycle = currentCycle,
          sofr = marketRate.annualRate,
          maxIssueAmount = maxIssueAmount,
          outstandingDebt = outstandingDebt,
          assetBase = assetBase,
          annualOperatingProfit = annualOperatingProfit,
          outstandingBondCount = activeBonds.size
        ))
    }
  }

  def getBondOffer(airlineId: Int, principal: Long, term: Int, currentCycle: Int): Either[String, BondOffer] = {
    getBondMarket(airlineId, currentCycle).flatMap(BondMarket.estimateOffer(principal, term, _))
  }
  
  case class LoanReply(maxLoan : Long, rejectionOption : Option[String])
}