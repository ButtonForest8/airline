package com.patson

import com.patson.data.CycleSource
import com.patson.stream.{CycleCompleted, SimulationEventStream}

import scala.concurrent.Await
import scala.concurrent.duration.Duration

object MainSingleCycle extends App {
  try {
    val cycle = CycleSource.loadCycle()
    MainSimulation.currentWeek = cycle
    val cycleEndTime = MainSimulation.startCycle(cycle)
    val nextCycle = cycle + 1
    CycleSource.setCycle(nextCycle)
    MainSimulation.postCycle(nextCycle)
    SimulationEventStream.publish(CycleCompleted(cycle, cycleEndTime))
    println(s"Completed simulation cycle $cycle at $cycleEndTime; next cycle is $nextCycle.")
  } finally {
    Await.result(actorSystem.terminate(), Duration.Inf)
  }
}
