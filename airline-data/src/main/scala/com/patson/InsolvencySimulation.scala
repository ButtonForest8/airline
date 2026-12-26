package com.patson

import com.patson.data._
import com.patson.model._
import com.patson.model.airplane.{AircraftLease, Airplane}
import com.patson.model.bank._
import com.patson.model.notice.GameOverNotice

/**
 * What creditors do about missed payments, once a week is booked. Lessors take back their aircraft, other creditors
 * force the airline into bankruptcy protection, and an airline that finds no deal with them there is liquidated.
 */
object InsolvencySimulation {
  def simulate(cycle: Int): Unit = {
    val arrearsByAirline = InsolvencySource.loadAllArrears()
    val protections = InsolvencySource.loadAllProtections()
    AirlineSource.loadAllAirlines(false).foreach { airline =>
      val isProtected = protections.get(airline.id).exists(_.isActive)
      if (isProtected || arrearsByAirline.contains(airline.id) || airline.getBalance() < 0) {
        repossessAircraft(airline, arrearsByAirline.getOrElse(airline.id, List.empty), cycle)
        protections.get(airline.id).filter(_.isActive) match {
          case Some(protection) => reviewProtection(airline, protection, cycle)
          case None => reviewDebts(airline, cycle)
        }
      }
    }
  }

  private def log(airline: Airline, message: String, cycle: Int, severity: LogSeverity.Value = LogSeverity.WARN): Unit =
    LogSource.insertLogs(List(Log(airline, message, LogCategory.FINANCE, severity, cycle)))

  private def weeks(count: Int): String = if (count == 1) "1 week" else s"$count weeks"

  private def repossessAircraft(airline: Airline, arrears: List[Arrears], cycle: Int): Unit = {
    val leases = LeaseSource.loadByAirline(airline.id)
    val taken = arrears.filter(_.kind == ArrearsKind.LEASE).flatMap { entry =>
      leases.get(entry.reference) match {
        case None => //the aircraft has gone back in the meantime, the debt has not
          InsolvencySource.deleteArrears(airline.id, entry)
          InsolvencySource.addArrears(airline.id, entry.copy(kind = ArrearsKind.LEASE_CLAIM))
          None
        case Some(lease) if entry.weeksOverdue(cycle) >= Insolvency.WEEKS_TO_REPOSSESSION =>
          returnToLessor(airline.id, entry.reference, lease, cycle)
          Some(entry.label)
        case _ => None
      }
    }
    if (taken.nonEmpty) {
      val list = taken.groupBy(identity).map { case (label, same) => s"${same.size} x $label" }.mkString(", ")
      log(airline, s"Lessors took back airplanes after ${Insolvency.WEEKS_TO_REPOSSESSION} weeks without rent: $list. They keep the deposits and claim the early termination fees.", cycle)
    }
  }

  /**
   * Gives an aircraft back without paying for it. The lessor keeps the deposit and is owed overdue rent and the
   * termination fee as far as the deposit does not cover them.
   */
  private def returnToLessor(airlineId: Int, airplaneId: Int, lease: AircraftLease, cycle: Int): Boolean = {
    val label = AirplaneSource.loadAirplaneById(airplaneId).map(InsolvencySimulation.leaseLabel).getOrElse("Airplane lease")
    val routeIds = AirplaneSource.loadAirplaneLinkAssignmentsByAirplaneId(airplaneId).assignments.keys.toList
    if (AirplaneSource.deleteAirplane(airplaneId, None) != 1) false
    else {
      routeIds.foreach(LinkSource.loadFlightLinkById(_).foreach(LinkSource.updateLink)) //capacity and frequency without the airplane

      val overdue = InsolvencySource.loadArrears(airlineId).filter(entry => entry.kind == ArrearsKind.LEASE && entry.reference == airplaneId)
      overdue.foreach(InsolvencySource.deleteArrears(airlineId, _))
      val claim = overdue.map(_.amount).sum + lease.terminationFee - lease.deposit
      if (claim > 0) {
        val since = overdue.map(_.sinceCycle).minOption.getOrElse(cycle)
        InsolvencySource.addArrears(airlineId, Arrears(ArrearsKind.LEASE_CLAIM, airplaneId, label, claim, since))
      } else if (claim < 0) {
        AirlineSource.adjustAirlineBalance(airlineId, -claim)
        AirlineSource.saveCashFlowItem(AirlineCashFlowItem(airlineId, CashFlowType.LEASE_DEPOSIT, -claim))
      }
      val derecognized = if (lease.isCommenced(cycle)) lease.liability - lease.rouAsset else 0L
      AirlineSource.saveTransaction(AirlineTransaction(airlineId, TransactionType.CAPITAL_GAIN, derecognized - lease.terminationFee))
      true
    }
  }

  def leaseLabel(airplane: Airplane): String = s"${airplane.model.name} lease"

  private def supplierCredit(airlineId: Int, cycle: Int): Long =
    Insolvency.supplierCredit(CreditSource.loadStanding(airlineId, cycle).profile.annualRevenue)

  private def reviewDebts(airline: Airline, cycle: Int): Unit = {
    val arrears = InsolvencySource.loadArrears(airline.id)
    val balance = AirlineSource.loadAirlineById(airline.id, false).map(_.getBalance()).getOrElse(0L)
    val petitionable = arrears.filter(_.kind != ArrearsKind.LEASE)
    val longest = petitionable.map(_.weeksOverdue(cycle)).maxOption.getOrElse(0)
    val suppliersLosePatience = balance < 0 && balance < -supplierCredit(airline.id, cycle)

    if (airline.isGenerated) {
      if (suppliersLosePatience && lastFlightProfit(airline.id, cycle) < 0) Airline.resetAirline(airline.id, 0)
    } else if (suppliersLosePatience || longest >= Insolvency.WEEKS_TO_PETITION) {
      val reason = if (suppliersLosePatience) "suppliers stopped giving you credit" else s"debts stayed unpaid for ${weeks(longest)}"
      file(airline, cycle, involuntary = true) match {
        case Right(protection) =>
          log(airline, s"Your creditors went to court because $reason. You are now under bankruptcy protection and have until week ${protection.deadline} to agree on a restructuring plan.", cycle)
        case Left(_) => liquidate(airline)
      }
    } else {
      val missed = arrears.filter(_.sinceCycle == cycle)
      if (missed.nonEmpty) {
        log(airline, s"You could not pay ${Money.short(missed.map(_.amount).sum)} that fell due this week: ${summarize(missed)}.", cycle)
      }
      arrears.filter(_.kind == ArrearsKind.LEASE).map(_.weeksOverdue(cycle)).maxOption.foreach { overdue =>
        if (overdue == Insolvency.WEEKS_TO_REPOSSESSION - 4) log(airline, "Lessors will take back airplanes in 4 weeks unless you pay the overdue rent.", cycle)
      }
      if (longest == Insolvency.WEEKS_TO_PETITION - 4) {
        log(airline, "Your creditors will take you to court in 4 weeks unless you pay. You can also file for bankruptcy protection yourself.", cycle)
      }
    }
  }

  private def summarize(arrears: List[Arrears]): String = {
    val labels = arrears.groupBy(_.label).map { case (label, same) => if (same.size == 1) label else s"${same.size} x $label" }.toList.sorted
    labels.take(4).mkString(", ") + (if (labels.size > 4) s" and ${labels.size - 4} more" else "")
  }

  /** airlines of the computer keep the simple rule: only the ones that lose money by flying go under */
  private def lastFlightProfit(airlineId: Int, cycle: Int): Long =
    IncomeSource.loadIncomeByAirline(airlineId, cycle - 1, Period.WEEKLY).map(_.links.profit).getOrElse(0L)

  private def reviewProtection(airline: Airline, protection: Protection, cycle: Int): Unit = {
    val balance = AirlineSource.loadAirlineById(airline.id, false).map(_.getBalance()).getOrElse(0L)
    val weeksLeft = protection.deadline - cycle
    if (weeksLeft <= 0 || (balance < 0 && balance < -supplierCredit(airline.id, cycle))) liquidate(airline)
    else if (cycle == protection.earliestPlanCycle) log(airline, "Your creditors are ready to vote on a restructuring plan.", cycle, LogSeverity.INFO)
    else if (weeksLeft == 13 || weeksLeft == 4) {
      log(airline, s"The court will liquidate your airline in $weeksLeft weeks unless your creditors accept a restructuring plan.", cycle)
    }
  }

  def filingRestriction(airlineId: Int, cycle: Int): Option[String] = {
    val owesAnything = BankSource.loadLoansByAirline(airlineId).nonEmpty || BankSource.loadCorporateBondsByAirline(airlineId).nonEmpty ||
      InsolvencySource.loadArrears(airlineId).nonEmpty || LeaseSource.loadByAirline(airlineId).nonEmpty ||
      AirlineSource.loadAirlineById(airlineId, false).exists(_.getBalance() < 0)
    Insolvency.filingRestriction(InsolvencySource.loadProtection(airlineId), owesAnything, cycle)
  }

  /** From now on old debts stand still, including unpaid rent and bills. New rent has to be paid */
  def file(airline: Airline, cycle: Int, involuntary: Boolean): Either[String, Protection] =
    filingRestriction(airline.id, cycle).toLeft {
      BankSource.loadCorporateBondsByAirline(airline.id).filter(bond => bond.lastPaymentCycle < bond.settlementCycle)
        .foreach(bond => BankSource.deleteCorporateBond(bond.id)) //investors do not hand over their money any more
      InsolvencySource.loadArrears(airline.id).filter(_.kind == ArrearsKind.LEASE).foreach { entry =>
        InsolvencySource.deleteArrears(airline.id, entry)
        InsolvencySource.addArrears(airline.id, entry.copy(kind = ArrearsKind.LEASE_CLAIM))
      }
      val overdraft = -AirlineSource.loadAirlineById(airline.id, false).map(_.getBalance()).getOrElse(0L)
      if (overdraft > 0) {
        InsolvencySource.addArrears(airline.id, Arrears(ArrearsKind.SUPPLIER, 0, "Unpaid bills", overdraft, cycle))
        AirlineSource.adjustAirlineBalance(airline.id, overdraft)
        AirlineSource.saveCashFlowItem(AirlineCashFlowItem(airline.id, CashFlowType.LOAN_PROCEEDS, overdraft)) //what was an overdraft is now debt
      }
      val protection = Protection(airline.id, cycle, involuntary)
      InsolvencySource.saveProtection(protection)
      if (!involuntary) log(airline, s"You filed for bankruptcy protection. Agree on a plan with your creditors by week ${protection.deadline}.", cycle, LogSeverity.INFO)
      protection
    }

  /** under protection an airline can walk away from any lease */
  def handBack(airlineId: Int, airplaneId: Int, cycle: Int): Either[String, Unit] =
    if (!InsolvencySource.isProtected(airlineId)) Left("Only possible under bankruptcy protection")
    else LeaseSource.loadByAirline(airlineId).get(airplaneId) match {
      case Some(lease) if returnToLessor(airlineId, airplaneId, lease, cycle) => Right(())
      case Some(_) => Left("Something went wrong, try again")
      case None => Left("Leased airplane not found")
    }

  /** a forced end and a chosen one are the same: everything is gone, and the player may found a new airline */
  def liquidate(airline: Airline): Unit = {
    NewsSimulation.reportCollapse(airline)
    Airline.resetAirline(airline.id, newBalance = 0, resetExtendedInfo = true)
    NoticeSource.saveTrackingNotice(airline.id, GameOverNotice())
  }

  private def average(amounts: List[Long]): Long = if (amounts.isEmpty) 0L else amounts.sum / amounts.size

  def loadCase(airlineId: Int, cycle: Int): RestructuringCase = {
    val arrears = InsolvencySource.loadArrears(airlineId)
    def overdue(kinds: ArrearsKind.Value*): Long = arrears.filter(entry => kinds.contains(entry.kind)).map(_.amount).sum
    val loans = BankSource.loadLoansByAirline(airlineId).map(loan => Math.max(0L, loan.remainingPrincipal(cycle))).sum
    val (juniorBonds, seniorBonds) = BankSource.loadCorporateBondsByAirline(airlineId).partition(_.junior)
    val leases = LeaseSource.loadByAirline(airlineId).values.toList
    val cash = AirlineSource.loadAirlineById(airlineId, false).map(_.getBalance()).getOrElse(0L)
    //only the latest weeks: what counts is the airline after its cuts. Rent is of the same weeks, as an airplane that just went back also stops earning
    val firstCycle = cycle - Insolvency.WEEKS_BEFORE_PLAN
    val rents = IncomeSource.loadIncomesByAirline(airlineId, firstCycle, cycle, Period.WEEKLY).map(_.others.leaseRent)
    val operations = CashFlowSource.loadCashFlowsByAirline(airlineId)
      .filter(flow => flow.period == Period.WEEKLY && flow.cycle < cycle && flow.cycle >= firstCycle).map(_.operation)

    RestructuringCase(
      claims = CreditorClaims(
        bank = loans + overdue(ArrearsKind.LOAN),
        senior = seniorBonds.map(_.principal).sum + overdue(ArrearsKind.BOND, ArrearsKind.LEASE_CLAIM, ArrearsKind.SUPPLIER),
        junior = juniorBonds.map(_.principal).sum + overdue(ArrearsKind.JUNIOR_BOND)),
      cash = cash,
      liquidationProceeds = Liquidation.proceeds(cash,
        airplanes = AirplaneSource.loadAirplanesByOwner(airlineId, false).filterNot(_.isLeased).map(Computation.calculateAirplaneSellValue(_).toLong).sum,
        airportAssets = AirportAssetSource.loadAirportAssetsByAirline(airlineId).map(_.sellValue).sum,
        bases = AirlineSource.loadAirlineBasesByAirline(airlineId).map(_.getValue).sum),
      extraLiquidationClaims = leases.map(lease => Math.max(0L, lease.terminationFee - lease.deposit)).sum + overdue(ArrearsKind.LEASE),
      weeklyCashFlow = average(operations) - average(rents),
      sofr = BankSource.loadLoanInterestRateByCycle(cycle).orElse(BankSource.loadLoanInterestRateByCycle(cycle - 1))
        .fold(EquityValuationSource.DEFAULT_SIMULATED_SOFR)(_.annualRate),
      overdueRent = overdue(ArrearsKind.LEASE),
      weeksToFirstVote = InsolvencySource.loadProtection(airlineId).filter(_.isActive).fold(0)(protection => Math.max(0, protection.earliestPlanCycle - cycle))
    )
  }

  /** Replaces all old debt by what the plan leaves of it, and hands creditors their shares */
  def emerge(airline: Airline, plan: RestructuringPlan, cycle: Int): Either[String, PlanOutcome] =
    InsolvencySource.loadProtection(airline.id).filter(_.isActive).toRight("The airline is not under bankruptcy protection").flatMap { protection =>
      val situation = loadCase(airline.id, cycle)
      val outcome = RestructuringPlan.evaluate(plan, situation)
      if (!outcome.isAccepted) Left(outcome.objections.mkString(". "))
      else EquityMarketSource.issueToCreditors(airline.id, cycle, plan.sharePercent, outcome.equityValue).map { _ =>
        BankSource.loadLoansByAirline(airline.id).foreach(loan => BankSource.deleteLoan(loan.id))
        BankSource.deleteCorporateBondsByAirline(airline.id)
        InsolvencySource.deleteAllArrears(airline.id)

        val List(bank, senior, junior) = Insolvency.waterfall(outcome.newDebt, situation.claims.byRank)
        if (bank > 0) BankSource.saveLoan(RestructuringPlan.newLoan(airline.id, bank, outcome.bankRate, plan.termWeeks, cycle))
        if (senior > 0) BankSource.saveCorporateBond(RestructuringPlan.newBond(airline.id, senior, outcome.bondYield, plan.termWeeks, cycle, junior = false))
        if (junior > 0) BankSource.saveCorporateBond(RestructuringPlan.newBond(airline.id, junior, outcome.juniorYield, plan.termWeeks, cycle, junior = true))
        InsolvencySource.saveProtection(protection.copy(emergedCycle = Some(cycle)))
        log(airline, s"Your creditors accepted the restructuring plan. ${Money.short(outcome.newDebt)} of ${Money.short(situation.claims.total)} in debt remains, and they own ${plan.sharePercent}% of the airline.", cycle, LogSeverity.INFO)
        outcome
      }
    }
}
