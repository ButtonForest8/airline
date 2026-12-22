package com.patson.model

import com.patson.model.airplane.{AircraftLease, Airplane, LeasePricing, Model}
import org.scalatest.{Matchers, WordSpecLike}

class LeaseSpec extends WordSpecLike with Matchers {
  val price = 100000000L
  val sofr = 0.045
  def sign(term: Int): AircraftLease = LeasePricing.sign(price, term, sofr, sofr + 0.04, commencementCycle = 10, autoRenew = false)

  def runToEnd(lease: AircraftLease): (Long, Long, Long) = {
    Iterator.iterate((lease, 0L, 0L, 0L)) { case (current, interest, principal, depreciation) =>
      val (weekInterest, weekPrincipal) = current.nextPayment
      (current.payWeek, interest + weekInterest, principal + weekPrincipal, depreciation + current.weeklyDepreciation)
    }.drop(lease.termWeeks).map { case (last, interest, principal, depreciation) =>
      last.liability shouldBe 0L
      last.rouAsset shouldBe 0L
      (interest, principal, depreciation)
    }.next()
  }

  "A lease" should {
    "start with a right-of-use asset equal to the present value of the rent" in {
      LeasePricing.TERMS.foreach { term =>
        val lease = sign(term)
        lease.rouAsset shouldBe lease.liability
        lease.liability should be < lease.weeklyRent * term
      }
    }

    "charge a leased airplane the interest part of its next rent, and an owned one nothing" in {
      val lease = sign(LeasePricing.TERMS.head).payWeek
      val owned = Airplane(Model.fromId(1), Airline.fromId(1), constructedCycle = 0, purchasedCycle = 0, condition = 100, depreciationRate = 1000, value = 1000000)
      owned.leaseInterestExpense shouldBe 0L
      owned.copy(lease = Some(lease)).leaseInterestExpense shouldBe lease.nextPayment._1
    }

    "settle the liability and fully depreciate the asset by the end of the term" in {
      LeasePricing.TERMS.foreach { term =>
        val lease = sign(term)
        val (interest, principal, depreciation) = runToEnd(lease)
        principal shouldBe lease.liability
        depreciation shouldBe lease.rouAsset
        Math.abs(interest + principal - lease.weeklyRent * term) should be < term.toLong
      }
    }

    "cost more per week the shorter it is" in {
      val rents = LeasePricing.TERMS.map(sign(_).weeklyRent)
      rents shouldBe rents.sorted.reverse
    }

    "split the liability into a current and a non-current part" in {
      val lease = sign(8 * 52)
      lease.currentLiability should be > 0L
      lease.currentLiability should be < lease.liability
      sign(52).currentLiability shouldBe sign(52).liability
    }

    "charge for early termination in proportion to the rent left" in {
      val lease = sign(5 * 52)
      lease.terminationFee shouldBe Math.round(lease.weeklyRent * 260 * 0.35)
      lease.copy(paymentsMade = 259).terminationFee shouldBe lease.weeklyRent * 4
    }

    "renew at a rent that follows the value of the airplane, down to a floor" in {
      val lease = sign(2 * 52)
      def renewed(value: Long) = LeasePricing.renew(lease, price, value, sofr, 0.085, 200)
      renewed(price).weeklyRent shouldBe lease.weeklyRent
      renewed(price * 8 / 10).weeklyRent should be < lease.weeklyRent
      renewed(0).weeklyRent shouldBe renewed(price * 6 / 10).weeklyRent
      renewed(price).deposit shouldBe lease.deposit
    }
  }
}
