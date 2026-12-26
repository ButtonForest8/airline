package com

import com.google.common.util.concurrent.ThreadFactoryBuilder
import org.apache.pekko.actor.ActorSystem
//import org.apache.pekko.stream.FlowMaterializer
import scala.concurrent.ExecutionContext
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
package object patson {
  //daemon threads, otherwise idle ones keep the process alive for another minute after the actor system is terminated.
  //The factory must not be defined here: the actor system starts threads while this object is still being initialized, so they would wait for each other
  private[this] val threadPool = Executors.newCachedThreadPool(new ThreadFactoryBuilder().setDaemon(true).build())
  implicit val actorSystem : ActorSystem = ActorSystem("rabbit-akka-stream", None, None, Some(ExecutionContext.fromExecutorService(threadPool)))

  import actorSystem.dispatcher

  //implicit val materializer = FlowMaterializer()
}