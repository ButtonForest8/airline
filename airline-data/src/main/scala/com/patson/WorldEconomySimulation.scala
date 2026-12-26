package com.patson

import com.patson.data.WorldEconomySource
import com.patson.model.economy.{EconomyPhase, WorldEconomy}

object WorldEconomySimulation {
  private val HISTORY_WEEKS = 520

  /** Moves the economy up to the given week. Does nothing if that has already happened */
  def simulate(cycle: Int): Unit = WorldEconomySource.loadLatest() match {
    case None =>
      //demand never changed in the weeks before an older game got an economy
      val pastWeeks = Math.max(0, cycle - HISTORY_WEEKS) until cycle
      WorldEconomySource.save(pastWeeks.map(week => WorldEconomy(week, EconomyPhase.Growth, cycle, trend = 0, activity = 0)).toList :+ WorldEconomy.start(cycle))
    case Some(latest) if latest.cycle < cycle =>
      WorldEconomySource.save(Iterator.iterate(latest)(_.next()).slice(1, cycle - latest.cycle + 1).toList)
      WorldEconomySource.deleteBefore(cycle - HISTORY_WEEKS)
    case _ =>
  }
}
