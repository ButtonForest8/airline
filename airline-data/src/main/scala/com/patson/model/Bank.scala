package com.patson.model

import com.patson.data.{AirportAssetSource, BankSource, CreditSource}
import com.patson.data.CycleSource
import com.patson.data.AirlineSource
import com.patson.data.AirplaneSource
import com.patson.data.{InsolvencySource, LeaseSource, WorldEconomySource}
import com.patson.model.bank._

object Bank {
  //val LOAN_TERMS = Map(52 -> 0.25 , 2 * 52 -> 0.28, 3 *52 -> 0.32, 5 * 52 -> 0.35)
  val WEEKS_PER_YEAR = 52
  val LOAN_TERMS = List[Int](WEEKS_PER_YEAR, 2 * WEEKS_PER_YEAR, 3 * WEEKS_PER_YEAR, 4 * WEEKS_PER_YEAR, 5 * WEEKS_PER_YEAR)
  val MAX_LOANS = 10
  val MIN_LOAN_AMOUNT = 10000
  val MAX_LOAN_AMOUNT = 500000000 //500 million as max
  val LOAN_REAPPLY_MIN_INTERVAL = 13 //only every quarter
  val LOAN_BASE_SPREAD = BigDecimal(0.04) //for lease accounting; loans are priced off the airline's credit rating
  val BOND_MARKET_RATE_UNAVAILABLE = "The simulated SOFR market rate is not available yet"
  def getMaxLoan(airlineId : Int) : LoanReply = {
    val currentCycle = CycleSource.loadCycle()
    getMaxLoan(CreditSource.loadStanding(airlineId, currentCycle), currentCycle)
  }

  def getMaxLoan(standing : CreditStanding, currentCycle : Int) : LoanReply = {
    val existingLoans = standing.loans

    if (existingLoans.size >= MAX_LOANS) {
      return LoanReply(0, Some("Only up to " + MAX_LOANS + " loans are allowed"))
    }
    standing.loanRestriction(MIN_LOAN_AMOUNT).foreach { reason => return LoanReply(0, Some(reason)) }

    existingLoans.sortBy(_.creationCycle).lastOption.foreach { previousLoan =>//check the last loan if there's one
      val weeksFromLastLoan = currentCycle - previousLoan.creationCycle
      if (weeksFromLastLoan < LOAN_REAPPLY_MIN_INTERVAL) {
        return LoanReply(0, Some("Can only apply next loan in " + (LOAN_REAPPLY_MIN_INTERVAL - weeksFromLastLoan) + " weeks"))
      }
    }

    //20% of the assets a bank can take as security plus two years of operating profit
    val totalCredit = (standing.profile.collateral * 0.2).toLong + standing.profile.annualOperatingProfit * 2

    //lessors' claims count against the airline's credit like any other debt
    val liability = existingLoans.map(_.remainingPayment(currentCycle)).sum + standing.profile.leases

    val availableLoanAmount = List(
      totalCredit - liability,
      DebtPricing.debtCapacity(standing, refinancing = false),
      standing.debtHeadroom.getOrElse(Long.MaxValue),
      MAX_LOAN_AMOUNT.toLong
    ).min

    if (availableLoanAmount >= MIN_LOAN_AMOUNT) {
      LoanReply(availableLoanAmount, None)
    } else {
      LoanReply(0, Some("The bank does not want to provide you any loan at this moment. Try to improve your profit."))
    }
  }

  /** a loan of the given size in every term, priced off the airline's credit, together with the covenants on offer */
  def getLoanQuote(standing : CreditStanding, principal : Long, choice : LoanCovenantChoice, currentCycle : Int) : Either[String, LoanQuote] =
    BankSource.loadLoanInterestRateByCycle(currentCycle).toRight(BOND_MARKET_RATE_UNAVAILABLE)
      .map(sofr => quoteLoan(standing, principal, choice, sofr.annualRate, currentCycle, WorldEconomySource.loadForCycle(currentCycle).creditStress))

  def quoteLoan(standing : CreditStanding, principal : Long, choice : LoanCovenantChoice, sofr : BigDecimal, currentCycle : Int, economyStress : BigDecimal = BigDecimal(0)) : LoanQuote = {
    val afterBorrowing = standing.profile.withLoan(principal, sofr + standing.rating.spread)
    val spread = standing.pricingRating(afterBorrowing).spread * DebtPricing.LOAN_SPREAD_FACTOR
    val leverageLimit = Covenants.leverageLimit(afterBorrowing)
    val minimumCash = Covenants.minimumCash(afterBorrowing, principal)
    val covenants = LoanCovenants(
      maxLeverage = if (choice.leverage) leverageLimit.toOption else None,
      minCash = if (choice.cash) minimumCash.toOption else None)
    val discount = spread * (covenants.maxLeverage.fold(BigDecimal(0))(_ => Covenants.LEVERAGE_DISCOUNT) +
      covenants.minCash.fold(BigDecimal(0))(_ => Covenants.CASH_DISCOUNT))

    LoanQuote(
      options = getLoanOptions(principal, DebtPricing.round(sofr + spread - discount + economyStress * DebtPricing.LOAN_SPREAD_FACTOR), currentCycle).map(_.copy(covenants = covenants)),
      leverageLimit = leverageLimit,
      minimumCash = minimumCash,
      leverageDiscount = DebtPricing.round(spread * Covenants.LEVERAGE_DISCOUNT),
      cashDiscount = DebtPricing.round(spread * Covenants.CASH_DISCOUNT),
      ratingAfterBorrowing = CreditScorecard.assess(afterBorrowing).rating,
      leverageAfterBorrowing = afterBorrowing.leverage)
  }

  def getLoanOptions(principal : Long, annualRate : BigDecimal, currentCycle : Int) = {
      LOAN_TERMS.map { term =>
        //Payment = P x (r / n) x (1 + r / n)^n(t)] / ((1 + r / n)^n(t) - 1)
        val years = term / WEEKS_PER_YEAR
        val baseAnnualRate = annualRate
        val annualRateByTerm = baseAnnualRate + (years - 1) * DebtPricing.LOAN_TERM_PREMIUM_PER_YEAR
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
    val overdue = BigInt(InsolvencySource.loadArrears(airlineId).map(_.amount).sum)
    (loanPrincipal + bondPrincipal + overdue).min(BigInt(Long.MaxValue)).toLong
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

  /** @param refinancing the issue replaces a bond that matures at this moment */
  def getBondMarket(airlineId: Int, currentCycle: Int, refinancing: Boolean = false, junior: Boolean = false): Either[String, BondMarketSnapshot] =
    BankSource.loadLoanInterestRateByCycle(currentCycle)
      .orElse(if (refinancing) BankSource.loadLoanInterestRateByCycle(currentCycle - 1) else None) //bonds mature before the new week has a rate
      .toRight(BOND_MARKET_RATE_UNAVAILABLE)
      .map(rate => BondMarketSnapshot(currentCycle, rate.annualRate, CreditSource.loadStanding(airlineId, currentCycle), refinancing, junior, WorldEconomySource.loadForCycle(currentCycle).creditStress))

  case class LoanReply(maxLoan : Long, rejectionOption : Option[String])

  /** a covenant that is not on offer comes with the reason */
  case class LoanQuote(
    options : List[Loan],
    leverageLimit : Either[String, BigDecimal],
    minimumCash : Either[String, Long],
    leverageDiscount : BigDecimal,
    cashDiscount : BigDecimal,
    ratingAfterBorrowing : CreditRating,
    leverageAfterBorrowing : Option[Double]
  )
}
