package com.patson

import com.patson.model._

import java.util
import scala.collection.immutable

/**
  * The links available to passengers, flattened into arrays so that searching for routes needs no hash lookup and creates
  * (almost) no objects. Built once, then shared by the searches of all the passenger groups - it is thread safe.
  *
  * Every link has 2 edges, one per direction. "Vertices" are the airports, numbered from 0.
  *
  * The order of the edges matters: distances are updated while the edges are walked through, so it has to follow the order of the links.
  *
  * @param edgeLinks index (in links) of the link of each edge
  * @param edgeInverted whether the edge goes from link.to to link.from
  */
class RouteNetwork private(links : Array[Transport], edgeLinks : Array[Int], edgeInverted : Array[Boolean], activeAirportIds : collection.Set[Int], allianceIdByAirlineId : util.Map[Int, Int]) {
  import RouteNetwork._

  private[this] val edgeCount = edgeLinks.length
  private[this] val vertexByAirportId = new util.HashMap[Integer, Integer]()
  private[this] val edgeFrom = new Array[Int](edgeCount)
  private[this] val edgeTo = new Array[Int](edgeCount)

  for (edge <- 0 until edgeCount) {
    edgeFrom(edge) = getOrCreateVertex(fromAirport(edge).id)
    edgeTo(edge) = getOrCreateVertex(toAirport(edge).id)
  }

  private[this] val vertexCount = vertexByAirportId.size
  private[this] val initialDistances = new Array[Double](vertexCount)
  activeAirportIds.foreach { airportId =>
    val vertex = vertexByAirportId.get(airportId)
    if (vertex != null) {
      initialDistances(vertex) = UNREACHED_DISTANCE
    }
  }

  private[this] val linkIds : Array[Int] = links.map(_.id)
  private[this] val airlineIds : Array[Int] = links.map(_.airline.id)
  private[this] val allianceIds : Array[Int] = links.map { link => //0 if not in any alliance
    if (allianceIdByAirlineId.containsKey(link.airline.id)) allianceIdByAirlineId.get(link.airline.id) else 0
  }
  private[this] val isFlight : Array[Boolean] = links.map(_.transportType == TransportType.FLIGHT)
  private[this] val isGenericTransit : Array[Boolean] = links.map(_.transportType == TransportType.GENERIC_TRANSIT)
  private[this] val frequencies : Array[Int] = { //by link, then by link class. Only flights use it
    val result = new Array[Int](links.length * LINK_CLASS_COUNT)
    for (i <- links.indices if isFlight(i); linkClass <- LinkClass.values) {
      result(frequencyIndex(i, linkClass)) = links(i).frequencyByClass(linkClass)
    }
    result
  }

  private[this] def frequencyIndex(link : Int, linkClass : LinkClass) = link * LINK_CLASS_COUNT + linkClass.level - 1

  private[this] def getOrCreateVertex(airportId : Int) : Int = {
    val existing = vertexByAirportId.get(airportId)
    if (existing != null) {
      existing
    } else {
      val vertex = vertexByAirportId.size
      vertexByAirportId.put(airportId, vertex)
      vertex
    }
  }

  private[this] def fromAirport(edge : Int) : Airport = {
    val link = links(edgeLinks(edge))
    if (edgeInverted(edge)) link.to else link.from
  }

  private[this] def toAirport(edge : Int) : Airport = {
    val link = links(edgeLinks(edge))
    if (edgeInverted(edge)) link.from else link.to
  }

  /**
    * Find the cheapest routes from the home airport of the passenger group to each of the toAirports (absent from the result if there is none)
    */
  private def findRoutes(passengerGroup : PassengerGroup, toAirports : collection.Set[Airport], maxIteration : Int, edges : EdgeSource) : immutable.Map[Airport, Route] = {
    val originVertex = vertexByAirportId.get(passengerGroup.fromAirport.id)
    if (originVertex == null) { //no link serves the home airport
      return immutable.Map.empty
    }
    val origin : Int = originVertex

    val usableEdges = edges.usableEdges
    val usableEdgeCount = edges.usableEdgeCount

    val distances = initialDistances.clone()
    distances(origin) = 0
    var predecessors = new Array[Int](vertexCount) //the edge that leads to each vertex
    util.Arrays.fill(predecessors, NONE)
    var legCosts = new Array[Double](vertexCount) //cost of that edge, including the connection cost
    var activeVertices = new Array[Boolean](vertexCount)
    activeVertices(origin) = true
    val assetDiscounts = new Array[Option[(Double, List[AirportAsset])]](vertexCount) //null if not computed yet

    val connectionCostMultiplier = passengerGroup.preference.connectionCostRatio * passengerGroup.preference.preferredLinkClass.priceMultiplier //connection cost should take into consideration of preferred link class too

    var iteration = 0
    var hasActiveVertices = true
    while (iteration < maxIteration && hasActiveVertices) {
      //Always look up the previous leg from the last iteration, and write to a copy. Otherwise, the leg from A to B could be replaced after
      //its connection cost was already used for the leg from B to C.
      //This only addresses the issue within a single iteration, a later iteration could still replace an earlier leg.
      val newPredecessors = predecessors.clone()
      val newLegCosts = legCosts.clone()
      val newActiveVertices = new Array[Boolean](vertexCount)
      hasActiveVertices = false

      var i = 0
      while (i < usableEdgeCount) {
        val edge = usableEdges(i)
        i += 1
        val from = edgeFrom(edge)
        if (activeVertices(from)) { //only need to re-run if the vertex was updated in last iteration
          val link = edgeLinks(edge)
          val predecessor = predecessors(from)

          var connectionCost = 0.0
          var isValid = true
          if (predecessor != NONE) { //then it should be a connection flight
            val predecessorLink = edgeLinks(predecessor)
            var flightTransit = false

            if (linkIds(link) == linkIds(predecessorLink)) { //going back and forth on the same link
              isValid = false
            } else if (!isFlight(predecessorLink) && !isFlight(link)) { //no back to back non flights (generic transit, HSR)
              isValid = false
            } else if (isGenericTransit(predecessorLink) || isGenericTransit(link)) {
              connectionCost = BASE_CONNECTION_COST
            } else if (!isFlight(predecessorLink) || !isFlight(link)) { //HSR
              connectionCost = HighSpeedRail.CONNECTION_COST
            } else {
              connectionCost = BASE_CONNECTION_COST
              //now look at the frequency of the link arriving at this FromAirport and the link (current link) leaving this FromAirport. check frequency
              val frequency = Math.max(frequencies(frequencyIndex(predecessorLink, edges.linkClass(predecessor))), frequencies(frequencyIndex(link, edges.linkClass(edge))))
              //if the bigger of the 2 is less than 42, impose extra layover time (if either one is frequent enough, then consider that as ok)
              if (frequency < 42) {
                connectionCost += (3.5 * 24 * 5) / frequency //each extra hour wait is like $5 more
              }

              val isSameAirlineOrAlliance = airlineIds(predecessorLink) == airlineIds(link) || (allianceIds(predecessorLink) != 0 && allianceIds(predecessorLink) == allianceIds(link))
              if (!isSameAirlineOrAlliance) { //switch airline, impose extra cost
                connectionCost += SWITCH_AIRLINE_COST
              }
              flightTransit = true
            }
            connectionCost *= connectionCostMultiplier

            if (flightTransit) {
              val transitAirport = fromAirport(edge)
              if (transitAirport.transitModifiers.nonEmpty) {
                val waitTimeDiscount = Math.min(0.5, transitAirport.computeTransitDiscount(edges.toConsideration(predecessor), edges.toConsideration(edge), passengerGroup))
                connectionCost *= (1 - waitTimeDiscount)
              }
            }
          }

          if (isValid) {
            val to = edgeTo(edge)
            val cost = Math.max(0, edges.cost(edge) + connectionCost) //just to avoid loop in graph
            var newDistance = distances(from) + cost

            if (assetDiscounts(to) == null) {
              val airport = toAirport(edge)
              assetDiscounts(to) = if (airport.assetPassengerCostModifiers.isEmpty) None else airport.computePassengerCostAssetDiscount(edges.toConsideration(edge), passengerGroup)
            }
            if (assetDiscounts(to).isDefined) {
              //discount scale by cost travelled so far ie bigger impact for pax from far away
              //however the discount should never be more than half the new cost, otherwise it COULD potentially get cheaper the further it goes
              newDistance -= Math.min(cost * 0.5, newDistance * assetDiscounts(to).get._1)
            }

            if (newDistance < distances(to)) {
              distances(to) = newDistance
              newPredecessors(to) = edge
              newLegCosts(to) = cost
              newActiveVertices(to) = true
              hasActiveVertices = true
            }
          }
        }
      }
      predecessors = newPredecessors
      legCosts = newLegCosts
      activeVertices = newActiveVertices
      iteration += 1
    }

    val legs = new Array[LinkConsideration](vertexCount) //the leg arriving at each vertex, shared by all the routes that go through it
    val result = immutable.Map.newBuilder[Airport, Route]
    toAirports.foreach { to =>
      val toVertex = vertexByAirportId.get(to.id)
      var walker : Int = if (toVertex == null) NONE else toVertex
      var route = List.empty[LinkConsideration]
      var visitedAssets = List.empty[AirportAsset]
      var hasFlight = false
      var foundSolution = false
      while (!foundSolution && walker != NONE) {
        val edge = predecessors(walker)
        if (edge == NONE) {
          walker = NONE
        } else {
          if (legs(walker) == null) {
            legs(walker) = edges.toLeg(edge, legCosts(walker))
          }
          route = legs(walker) :: route
          hasFlight ||= isFlight(edgeLinks(edge))
          val assetDiscount = assetDiscounts(walker)
          if (assetDiscount != null && assetDiscount.isDefined) {
            visitedAssets = visitedAssets ::: assetDiscount.get._2
          }
          walker = edgeFrom(edge)
          foundSolution = walker == origin && hasFlight //at least 1 leg has to be a flight. We don't want route with no flights
        }
      }
      if (foundSolution) {
        result += ((to, Route(route, distances(toVertex), visitedAssets)))
      }
    }
    result.result()
  }

  /**
    * The links as seen by a passenger group: which ones it can use, in which class and at what (perceived) cost
    */
  private class PassengerGroupEdges(passengerGroup : PassengerGroup, isEdgeAllowed : Int => Boolean, externalCostModifier : Option[CostModifier]) extends EdgeSource {
    private[this] val linkClasses = new Array[LinkClass](links.length)
    private[this] val costs = new Array[Double](links.length) //same for both directions
    private[this] val costComputed = new Array[Boolean](links.length)
    val usableEdges = new Array[Int](edgeCount)
    var usableEdgeCount = 0

    {
      val preferredLinkClass = passengerGroup.preference.preferredLinkClass
      var link = 0
      while (link < links.length) {
        linkClasses(link) = links(link).availableClassAtOrBelow(preferredLinkClass) //see if there are any seats for that class (or lower) left
        link += 1
      }
      var edge = 0
      while (edge < edgeCount) {
        if (linkClasses(edgeLinks(edge)) != null && isEdgeAllowed(edge)) {
          usableEdges(usableEdgeCount) = edge
          usableEdgeCount += 1
        }
        edge += 1
      }
    }

    override def linkClass(edge : Int) : LinkClass = linkClasses(edgeLinks(edge))

    override def cost(edge : Int) : Double = {
      val i = edgeLinks(edge)
      if (!costComputed(i)) {
        val modifier = if (externalCostModifier.isEmpty) 1.0 else externalCostModifier.get.value(links(i), linkClasses(i))
        costs(i) = passengerGroup.preference.computeCost(links(i), linkClasses(i), modifier)
        costComputed(i) = true
      }
      costs(i)
    }

    override def toConsideration(edge : Int) : LinkConsideration = toLeg(edge, cost(edge))

    override def toLeg(edge : Int, cost : Double) : LinkConsideration =
      LinkConsideration(links(edgeLinks(edge)), linkClass(edge), edgeInverted(edge), passengerGroup, externalCostModifier, SimpleCostProvider(cost))
  }

  //By edge. A foreign airline carrying passengers originating from a foreign airport depends on openness, other cases are always allowed
  private[this] val isDomestic = Array.tabulate(edgeCount)(edge => fromAirport(edge).countryCode == toAirport(edge).countryCode)
  private[this] val fromCountryCodes = Array.tabulate(edgeCount)(edge => fromAirport(edge).countryCode)

  /**
    * Whether each edge can be used by passengers originating from a country
    */
  private def allowedEdges(originCountryCode : String, countryOpenness : immutable.Map[String, Int]) : Array[Boolean] = {
    Array.tabulate(edgeCount) { edge =>
      isDomestic(edge) || fromCountryCodes(edge) == originCountryCode || countryOpenness(fromCountryCodes(edge)) >= Country.SIXTH_FREEDOM_MIN_OPENNESS
    }
  }
}

object RouteNetwork {
  private val UNREACHED_DISTANCE = 10000000.0
  private val NONE = -1
  private val LINK_CLASS_COUNT = LinkClass.values.size
  private val BASE_CONNECTION_COST = 25.0
  private val SWITCH_AIRLINE_COST = 75.0

  /**
    * What a search needs to know about the edges of the network
    */
  private trait EdgeSource {
    def usableEdges : Array[Int]
    def usableEdgeCount : Int
    def linkClass(edge : Int) : LinkClass
    /** cost of the link itself, without connection cost */
    def cost(edge : Int) : Double
    def toConsideration(edge : Int) : LinkConsideration
    def toLeg(edge : Int, cost : Double) : LinkConsideration
  }

  /**
    * Finds the routes of any passenger group on a fixed list of links. Thread safe
    */
  class Finder(links : List[Transport], activeAirportIds : collection.Set[Int], countryOpenness : immutable.Map[String, Int], allianceIdByAirlineId : util.Map[Int, Int], externalCostModifier : Option[CostModifier]) {
    private[this] val network = {
      val linkArray = links.toArray
      new RouteNetwork(linkArray, Array.tabulate(linkArray.length * 2)(_ / 2), Array.tabulate(linkArray.length * 2)(_ % 2 == 1), activeAirportIds, allianceIdByAirlineId)
    }
    private[this] val allowedEdgesByCountry = new util.concurrent.ConcurrentHashMap[String, Array[Boolean]]()

    def findRoutes(passengerGroup : PassengerGroup, toAirports : collection.Set[Airport], maxIteration : Int) : immutable.Map[Airport, Route] = {
      val allowedEdges = allowedEdgesByCountry.computeIfAbsent(passengerGroup.fromAirport.countryCode, countryCode => network.allowedEdges(countryCode, countryOpenness))
      network.findRoutes(passengerGroup, toAirports, maxIteration, new network.PassengerGroupEdges(passengerGroup, allowedEdges(_), externalCostModifier))
    }
  }

  /**
    * Finds the routes on links which already have a direction, a class and a cost
    */
  def findRoutes(passengerGroup : PassengerGroup, toAirports : collection.Set[Airport], activeAirportIds : collection.Set[Int], linkConsiderations : Array[LinkConsideration], allianceIdByAirlineId : util.Map[Int, Int], maxIteration : Int) : immutable.Map[Airport, Route] = {
    val network = new RouteNetwork(linkConsiderations.map(_.link), linkConsiderations.indices.toArray, linkConsiderations.map(_.inverted), activeAirportIds, allianceIdByAirlineId)
    val edges = new EdgeSource {
      override val usableEdges = linkConsiderations.indices.toArray
      override val usableEdgeCount = linkConsiderations.length
      override def linkClass(edge : Int) = linkConsiderations(edge).linkClass
      override def cost(edge : Int) = linkConsiderations(edge).cost
      override def toConsideration(edge : Int) = linkConsiderations(edge)
      override def toLeg(edge : Int, cost : Double) = linkConsiderations(edge).copyWithCost(cost)
    }
    network.findRoutes(passengerGroup, toAirports, maxIteration, edges)
  }
}
