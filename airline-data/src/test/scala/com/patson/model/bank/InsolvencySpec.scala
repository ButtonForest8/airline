package com.patson.model.bank

import org.scalatest.{Matchers, WordSpecLike}

class InsolvencySpec extends WordSpecLike with Matchers {
  import ArrearsKind._

  val rent = DuePayment(LEASE, 1, "rent", 100)
  val loan = DuePayment(LOAN, 2, "loan", 200)
  val bond = DuePayment(BOND, 3, "bond", 300)

  "Settling the week" should {
    "pay everything when there is enough cash" in {
      val result = Insolvency.settle(List.empty, List(bond, loan, rent), 600, 10)
      result.arrears shouldBe empty
      result.totalPaid shouldBe 600
    }

    "pay lessors first and leave the rest owed" in {
      val result = Insolvency.settle(List.empty, List(bond, loan, rent), 150, 10)
      result.paid shouldBe Map(LEASE -> 100, LOAN -> 50, BOND -> 0)
      result.arrears.map(entry => (entry.kind, entry.amount, entry.sinceCycle)) shouldBe List((LOAN, 150, 10), (BOND, 300, 10))
    }

    "pay nothing out of an overdraft" in {
      val result = Insolvency.settle(List.empty, List(rent), -500, 10)
      result.totalPaid shouldBe 0
      result.arrears.map(_.amount) shouldBe List(100)
    }

    "keep the clock running until the older part is paid" in {
      val older = List(Arrears(LEASE, 1, "rent", 100, 7))
      Insolvency.settle(older, List(rent), 99, 10).arrears.map(entry => (entry.amount, entry.sinceCycle)) shouldBe List((101, 7))
      Insolvency.settle(older, List(rent), 100, 10).arrears.map(entry => (entry.amount, entry.sinceCycle)) shouldBe List((100, 10))
      Insolvency.settle(older, List(rent), 200, 10).arrears shouldBe empty
    }

    "still collect on a loan that has run out" in {
      Insolvency.settle(List(Arrears(LOAN, 9, "old", 50, 1)), List.empty, 80, 10).totalPaid shouldBe 50
    }
  }

  "Filing" should {
    "need debts and a pause since the last time" in {
      Insolvency.filingRestriction(None, owesAnything = true, 100) shouldBe None
      Insolvency.filingRestriction(None, owesAnything = false, 100) should not be empty
      Insolvency.filingRestriction(Some(Protection(1, 90, involuntary = false)), owesAnything = true, 100) should not be empty
      Insolvency.filingRestriction(Some(Protection(1, 50, involuntary = false, Some(60))), owesAnything = true, 163) should not be empty
      Insolvency.filingRestriction(Some(Protection(1, 50, involuntary = false, Some(60))), owesAnything = true, 164) shouldBe None
    }
  }

  "A restructuring plan" should {
    val million = 1000000L
    //owes 100M, would bring 40M in a liquidation and earns 0.3M a week from flying
    val situation = RestructuringCase(CreditorClaims(30 * million, 60 * million, 10 * million), cash = 2 * million,
      liquidationProceeds = 40 * million, extraLiquidationClaims = 0, weeklyCashFlow = 300000, sofr = BigDecimal("0.04"),
      overdueRent = 0, weeksToFirstVote = 0)

    "serve creditors by rank" in {
      val outcome = RestructuringPlan.evaluate(RestructuringPlan(50, 50, 7 * 52), situation)
      outcome.votes.map(_.newDebt) shouldBe List(30 * million, 20 * million, 0)
      outcome.votes.map(_.inLiquidation) shouldBe List(30 * million, 10 * million, 0)
      outcome.isAccepted shouldBe true
    }

    "ask for shares in proportion to what is written off" in {
      RestructuringPlan.evaluate(RestructuringPlan(50, 49, 7 * 52), situation).isAccepted shouldBe false
      RestructuringPlan.minimumSharePercent(0) shouldBe RestructuringPlan.MAX_SHARE_PERCENT
      RestructuringPlan.minimumSharePercent(100) shouldBe 0
    }

    "be turned down when creditors do better in a liquidation" in {
      val rich = situation.copy(liquidationProceeds = 90 * million)
      RestructuringPlan.evaluate(RestructuringPlan(20, 80, 7 * 52), rich).votes.exists(!_.accepts) shouldBe true
    }

    "not get past the court if the airline cannot carry the debt" in {
      RestructuringPlan.evaluate(RestructuringPlan(50, 50, 7 * 52), situation.copy(weeklyCashFlow = -100000)).isAccepted shouldBe false
    }

    "not leave more debt than the airline is worth" in {
      RestructuringPlan.evaluate(RestructuringPlan(100, 0, 7 * 52), situation.copy(cash = 20 * million, weeklyCashFlow = 200000)).isAccepted shouldBe false
    }

    "need overdue rent to be paid and creditors to be ready" in {
      RestructuringPlan.evaluate(RestructuringPlan(50, 50, 7 * 52), situation.copy(overdueRent = 1)).isAccepted shouldBe false
      RestructuringPlan.evaluate(RestructuringPlan(50, 50, 7 * 52), situation.copy(weeksToFirstVote = 1)).isAccepted shouldBe false
    }

    "be suggested with the largest stake for the founder" in {
      val suggestion = RestructuringPlan.suggest(situation).get
      RestructuringPlan.evaluate(suggestion, situation).isAccepted shouldBe true
      suggestion.sharePercent should be < 50
      RestructuringPlan.suggest(situation.copy(weeklyCashFlow = -10 * million)) shouldBe None
    }
  }
}
