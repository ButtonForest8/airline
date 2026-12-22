package com.patson

import com.patson.data.CycleSource
import com.patson.stream.{CycleCompleted, SimulationEventStream}
import org.apache.pekko.actor.PoisonPill
import org.apache.pekko.pattern.gracefulStop

import scala.concurrent.Await
import scala.concurrent.duration._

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
    //the event stream has its own actor system, which would keep the process alive. Let it deliver what is queued, then stop it
    Await.ready(gracefulStop(SimulationEventStream.mainActor, 10.seconds, PoisonPill), 15.seconds)
    Await.result(SimulationEventStream.system.terminate(), Duration.Inf)
    Await.result(actorSystem.terminate(), Duration.Inf)
  }
}
