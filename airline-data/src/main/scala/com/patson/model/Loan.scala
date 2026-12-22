package com.patson.model

import com.patson.model.bank.{Covenants, LoanCovenants}

case class Loan(airlineId : Int, principal : Long, annualRate : BigDecimal, creationCycle : Int, lastPaymentCycle : Int, term : Int, var id : Int = 0,
                covenants : LoanCovenants = LoanCovenants(), failedTests : Int = 0) extends IdObject {
  val WEEKS_PER_YEAR = 52
  val EARLY_PAYMENT_FEE_RATE = 0.01
  //Payment = P x (r / n) x (1 + r / n)^n(t)] / ((1 + r / n)^n(t) - 1)
  val weeklyRate = annualRate.toDouble / WEEKS_PER_YEAR
  val weeklyPayment : Long = Math.ceil(principal * weeklyRate * Math.pow(1 + weeklyRate, term) / (Math.pow(1 + weeklyRate, term) - 1)).toLong
  val interest = weeklyPayment * term - principal
  val total = principal + interest

  val remainingTerm = (currentCycle : Int) => creationCycle + term - currentCycle
  val remainingPayment : (Int => Long)= (currentCycle : Int) => (total - (term - remainingTerm(currentCycle)) * weeklyPayment).toLong
//  val remainingInterest = (currentCycle : Int) => interestWeeklyPayment(currentCycle) * remainingTerm
  val remainingPrincipal : (Int => Long) = (currentCycle : Int) => {
    val paidMonth = currentCycle - creationCycle
    (principal * Math.pow(1 + weeklyRate, paidMonth) - weeklyPayment * (Math.pow(1 + weeklyRate, paidMonth) - 1) / weeklyRate).toLong
  }

  val weeklyInterest : (Int => Long) = (currentCycle : Int) => {
    if (currentCycle <= creationCycle) {
      0
    } else {
      (remainingPrincipal(currentCycle - 1) * weeklyRate).toLong
    }
  }

  val weeklyPrincipal : (Int => Long) = (currentCycle : Int) => {
    if (currentCycle <= creationCycle) {
      0
    } else {
      weeklyPayment - weeklyInterest(currentCycle)
    }
  }


  //1% of what is repaid, as is usual for a term loan, or half of the remaining interest if that is less
  val earlyRepaymentFee : (Int => Long) = (currentCycle : Int) => {
    val halfOfInterest = (remainingPayment(currentCycle) - remainingPrincipal(currentCycle)) * 0.5
    Math.max(0, Math.min(remainingPrincipal(currentCycle) * EARLY_PAYMENT_FEE_RATE, halfOfInterest)).toLong
  }
  val earlyRepayment : (Int => Long) = (currentCycle : Int) => remainingPrincipal(currentCycle) + earlyRepaymentFee(currentCycle)

  /** extra interest charged while a covenant is in breach, on top of the regular payment */
  def weeklyStepUp(currentCycle : Int) : Long =
    if (failedTests == 0 || currentCycle <= creationCycle) 0
    else (BigDecimal(Math.max(0L, remainingPrincipal(currentCycle - 1))) * Covenants.stepUp(failedTests) / WEEKS_PER_YEAR).toLong
}


