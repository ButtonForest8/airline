package com.patson

import com.patson.data._
import com.patson.model._
import com.patson.model.bank._

import scala.collection.mutable.ListBuffer

/**
 * Rating reviews and loan covenant tests. Runs at the start of a week, once the past week is booked, so that fees and
 * repayments are part of the new week like anything else the airline does.
 */
object CreditSimulation {
  def simulate(cycle: Int): Unit = {
    val loansByAirline = BankSource.loadLoansByCriteria(List.empty).groupBy(_.airlineId)
    val isReviewWeek = cycle % CreditRating.REVIEW_INTERVAL == 0
    val logs = ListBuffer[Log]()
    val protectedAirlineIds = InsolvencySource.loadAllProtections().values.filter(_.isActive).map(_.airlineId).toSet

    AirlineSource.loadAllAirlines(false).foreach { airline =>
      def log(message: String, severity: LogSeverity.Value): Unit =
        logs += Log(airline, message, LogCategory.FINANCE, severity, cycle)

      loansByAirline.getOrElse(airline.id, List.empty)
        .filterNot(loan => protectedAirlineIds.contains(loan.airlineId)) //banks cannot enforce anything under protection
        .filter(loan => !loan.covenants.isEmpty && loan.remainingTerm(cycle) > 0)
        .foreach { loan =>
          val weeksToTest = Covenants.weeksToNextTest(loan.creationCycle, cycle)
          val isTestDue = Covenants.isTestDue(loan.creationCycle, cycle)
          if (isTestDue || weeksToTest == Covenants.WARNING_WEEKS || loan.failedTests > 0) {
            //reloaded for every loan, as a called loan changes the picture for the next one
            testLoan(loan, CreditSource.loadStanding(airline.id, cycle).profile, cycle, isTestDue, weeksToTest, log)
          }
        }

      if (isReviewWeek) reviewRating(airline.id, cycle, log)
    }
    LogSource.insertLogs(logs.toList)
  }

  private def testLoan(loan: Loan, profile: CreditProfile, cycle: Int, isTestDue: Boolean, weeksToTest: Int,
                       log: (String, LogSeverity.Value) => Unit): Unit = {
    val name = s"${Money.short(loan.principal)} loan"
    val breaches = loan.covenants.breaches(profile)

    if (breaches.isEmpty) {
      if (loan.failedTests > 0) {
        BankSource.updateLoanFailedTests(loan.id, 0)
        log(s"Covenant breach on your $name is cured. The rate is back to normal.", LogSeverity.INFO)
      }
    } else if (isTestDue) {
      val outstanding = Math.max(0L, loan.remainingPrincipal(cycle))
      val failedTests = loan.failedTests + 1
      val cashToKeep = profile.annualRevenue / Bank.WEEKS_PER_YEAR * Covenants.WEEKS_OF_REVENUE_LEFT_AFTER_CALL
      val balance = AirlineSource.loadAirlineById(loan.airlineId, false).map(_.getBalance()).getOrElse(0L)

      if (failedTests >= Covenants.FAILED_TESTS_TO_DEFAULT && balance - outstanding >= cashToKeep) {
        AirlineSource.adjustAirlineBalance(loan.airlineId, -outstanding)
        AirlineSource.saveCashFlowItem(AirlineCashFlowItem(loan.airlineId, CashFlowType.LOAN_PRINCIPAL_REPAYMENT, -outstanding))
        BankSource.deleteLoan(loan.id)
        log(s"The bank called your $name after $failedTests failed covenant tests and took back ${Money.short(outstanding)}.", LogSeverity.WARN)
      } else {
        val fee = (BigDecimal(outstanding) * Covenants.WAIVER_FEE_RATE).toLong
        AirlineSource.adjustAirlineBalance(loan.airlineId, -fee)
        AirlineSource.saveCashFlowItem(AirlineCashFlowItem(loan.airlineId, CashFlowType.LOAN_INTEREST_PAYMENT, -fee))
        BankSource.updateLoanFailedTests(loan.id, failedTests)
        val stepUp = (Covenants.stepUp(failedTests) * 100).setScale(0, BigDecimal.RoundingMode.HALF_UP)
        val state = if (failedTests >= Covenants.FAILED_TESTS_TO_DEFAULT) "is in default" else "failed its covenant test"
        log(s"Your $name $state: ${breaches.mkString("; ")}. Waiver fee ${Money.short(fee)}, rate raised by $stepUp% until cured.", LogSeverity.WARN)
      }
    } else if (loan.failedTests == 0) { //only looked at four weeks ahead of a test
      log(s"Your $name would fail its covenant test in $weeksToTest weeks: ${breaches.mkString("; ")}.", LogSeverity.WARN)
    }
  }

  private def reviewRating(airlineId: Int, cycle: Int, log: (String, LogSeverity.Value) => Unit): Unit = {
    val standing = CreditSource.loadStanding(airlineId, cycle)
    if (standing.profile.trackRecordWeeks > 0) {
      val assessment = standing.assessment
      standing.published match {
        case None =>
          CreditSource.saveRatingAction(RatingAction(airlineId, cycle, assessment.rating, None, assessment.score))
          log(s"Your airline received its first credit rating: ${assessment.rating.label}.", LogSeverity.INFO)
        case Some(published) =>
          val reviewed = CreditRating.review(published, assessment)
          if (reviewed != published) {
            CreditSource.saveRatingAction(RatingAction(airlineId, cycle, reviewed, Some(published), assessment.score))
            val direction = if (reviewed.isWorseThan(published)) "downgraded" else "upgraded"
            val outlook = CreditRating.outlook(reviewed, assessment.rating).toLowerCase
            val milestone =
              if (reviewed.isInvestmentGrade && !published.isInvestmentGrade) " You are now investment grade, so debt and payout limits on your bonds are suspended."
              else if (published.isInvestmentGrade && !reviewed.isInvestmentGrade) " You are no longer investment grade, so debt and payout limits on your bonds apply again."
              else ""
            log(s"Credit rating $direction from ${published.label} to ${reviewed.label}, outlook $outlook.$milestone",
              if (direction == "downgraded") LogSeverity.WARN else LogSeverity.INFO)
          }
      }
    }
  }
}
