package com.patson

import com.patson.data.AirportSource
import com.patson.model.{PassengerType, _}
import org.scalatest.{Matchers, WordSpecLike}
 
class DemandGeneratorSpec extends WordSpecLike with Matchers {
  val DEFAULT_RELATIONSHIP = 0
  
  "real route demand".must {
    def airport(iata : String, countryCode : String, latitude : Double, longitude : Double, population : Long, id : Int) =
      Airport(iata, "", "", latitude, longitude, countryCode, "", "EU", size = 3, baseIncome = 97307, basePopulation = population, 0, id = id)
    def demand(from : Airport, to : Airport, passengerType : PassengerType.Value) = DemandGenerator.computeDemandBetweenAirports(from, to, 5, passengerType).total
    def totalDemand(airport1 : Airport, airport2 : Airport) =
      List(PassengerType.BUSINESS, PassengerType.TOURIST).map(passengerType => demand(airport1, airport2, passengerType) + demand(airport2, airport1, passengerType)).sum

    val oslo = airport("OSL", "NO", 60.19, 11.10, 1095315, 1)
    val tromso = airport("TOS", "NO", 69.68, 18.92, 48589, 2)
    val sogndal = airport("SOG", "NO", 61.16, 7.14, 4360, 3)

    "be about a third of the real traffic".in {
      totalDemand(oslo, tromso).should(be >= 2050 and be <= 2300)
      totalDemand(oslo, sogndal).should(be >= 100 and be <= 120)
    }
    "be the same in both directions".in {
      demand(oslo, tromso, PassengerType.BUSINESS) shouldBe demand(tromso, oslo, PassengerType.BUSINESS)
    }
    "never lower the demand of the formula".in {
      val hugeOslo = airport("OSL", "NO", 60.19, 11.10, 500000000, 1)
      val hugeTromso = airport("TOS", "NO", 69.68, 18.92, 50000000, 2)
      totalDemand(hugeOslo, hugeTromso).should(be > 100000)
    }
    "cover other countries, also those with only a national total".in {
      def weekly(iata1 : String, iata2 : String, countryCode : String) =
        RealRouteDemand.weeklyDemand(airport(iata1, countryCode, 0, 0, 1000000, 5), airport(iata2, countryCode, 5, 5, 1000000, 6), relationship = 5).getOrElse(0.0) * 4
      weekly("MEL", "SYD", "AU").should(be >= 21000.0 and be <= 24000.0)
      weekly("CGH", "SDU", "BR").should(be >= 8000.0 and be <= 16000.0)
      weekly("NBO", "MBA", "KE").should(be >= 1000.0 and be <= 4500.0)
    }
    "cover international routes, unless the countries are hostile".in {
      val alicante = airport("ALC", "ES", 38.28, -0.56, 1000000, 7)
      def weekly(relationship : Int) = RealRouteDemand.weeklyDemand(oslo, alicante, relationship).map(_ * 4)
      weekly(0).get.should(be >= 950.0 and be <= 1150.0)
      weekly(-2) shouldBe weekly(0)
      weekly(-3) shouldBe None
      DemandGenerator.computeDemandBetweenAirports(oslo, alicante, -4, PassengerType.TOURIST).total shouldBe 0
    }
    "count people who change planes from where they start to where they end".in {
      val stavanger = airport("SVG", "NO", 58.88, 5.64, 300000, 8)
      totalDemand(stavanger, tromso).should(be >= 250 and be <= 400)
      val doha = airport("DOH", "QA", 25.27, 51.61, 0, 9)
      val london = airport("LHR", "GB", 51.47, -0.45, 0, 10)
      RealRouteDemand.weeklyDemand(doha, london, 0).get * 4 should be < 1200.0 //most of the 1.3 million passengers on these flights change planes in Doha
    }
    "list every route once".in {
      val source = scala.io.Source.fromInputStream(getClass.getResourceAsStream("/real-journeys.csv"), "UTF-8")
      val routes = try source.getLines().drop(1).map(_.split(",")).toList finally source.close()
      routes.foreach { route =>
        route.length shouldBe 3
        route(0) should not be route(1)
        route(2).toInt should be > 0
      }
      routes.map(route => Set(route(0), route(1))).distinct.size shouldBe routes.size
    }
    "cover Longyearbyen".in {
      val longyearbyen = airport("LYR", "NO", 78.25, 15.47, 2417, 10)
      totalDemand(oslo, longyearbyen).should(be >= 200 and be <= 260)
      totalDemand(tromso, longyearbyen).should(be >= 130 and be <= 170)
    }
    "leave routes without data alone".in {
      val unlisted = airport("XXX", "NO", 69.68, 18.92, 48589, 4)
      totalDemand(oslo, unlisted).should(be < 50)
    }
  }

  "isolated towns".must {
    def town(population : Long) = {
      val result = Airport("ZZZ", "", "", 56.54, -79.25, "CA", "", "NA", size = 2, baseIncome = 50235, basePopulation = population, 0, id = 1) //where Sanikiluaq is
      result.initFeatures(List(AirportFeature(AirportFeatureType.ISOLATED_TOWN, 3)))
      result
    }
    lazy val hubs = AirportSource.loadAllAirports().filter(_.basePopulation >= IsolatedTownFeature.HUB_MIN_POP)
    def trips(from : Airport) = hubs.map(to => PassengerType.values.toList.map(DemandGenerator.computeDemandBetweenAirports(from, to, 0, _).total).sum)

    "only get as many trips as they have people for".in {
      trips(town(1000)).sum.should(be >= 50 and be <= 250)
      trips(town(100)).sum.should(be >= 5 and be <= 20)
      trips(town(1000)).count(_ > 0) should be <= 4
    }
    "get more trips to more hubs when they are bigger".in {
      trips(town(6000)).sum should be > trips(town(1000)).sum * 3
      trips(town(6000)).count(_ > 0) should be > 15
    }
  }

  "small gateway airports".must {
    lazy val gateways = AirportSource.loadAllAirports(loadFeatures = true).filter(airport => airport.basePopulation > 0 && GatewayAirportFeature.isGateway(airport))
    def island(population : Long) = { //where Norfolk Island is
      val result = Airport("ZZZ", "", "", -29.04, 167.94, "NF", "", "OC", size = 2, baseIncome = 50235, basePopulation = population, 0, id = -1)
      result.initFeatures(List(AirportFeature(AirportFeatureType.GATEWAY_AIRPORT, 0)))
      result
    }
    def trips(from : Airport, to : Airport) = List(PassengerType.BUSINESS, PassengerType.TOURIST).map(DemandGenerator.computeDemandBetweenAirports(from, to, 0, _).total).sum
    def bonusTrips(population : Long) = gateways.filter(_.iata != "NLK").map(gateway => trips(island(population), gateway))

    "only get as many trips as they have people for".in {
      bonusTrips(900).sum.should(be >= 30 and be <= 200)
      bonusTrips(900).count(_ > 0) shouldBe 1
      bonusTrips(100).sum.should(be >= 5 and be <= 20)
    }
    "get the same trips in both directions".in {
      gateways.filter(_.iata != "NLK").map(gateway => trips(gateway, island(900))).sum.should(be >= 30 and be <= 200)
    }
    "keep all partners when they are bigger".in {
      GatewayAirportFeature.getPartnerCount(900) shouldBe 1
      GatewayAirportFeature.getPartnerCount(16000) should be >= gateways.size
      GatewayAirportFeature.getPartnerCount(20000000) should be >= gateways.size
      bonusTrips(20000).sum should be > bonusTrips(900).sum * 10
    }
  }

  "generateDemand".must {
    "Generate more demand with higher pop to airports".in {
       val highPopulation = 10000000
       val lowPopulation = highPopulation / 2
       val income = 50000
       val fromAirport = Airport("", "", "", latitude= 0, longitude = 0, "A", "", "", size = 3, baseIncome = income, basePopulation = highPopulation, 0, id = 1)
       val highPopToAirport = Airport("", "", "", latitude = 0, longitude = 180, "B", "", "", size = 3, baseIncome = income, basePopulation = highPopulation, 0, id = 2)
       val lowPopToAirport =  Airport("", "", "", latitude = 0, longitude = 180, "B", "", "", size = 3, baseIncome = income, basePopulation = lowPopulation, 0, id = 3)
      
       //val totalWorldPower = fromAirport.power + highPopToAirport.power + lowPopToAirport.power
       val highPopDemand = DemandGenerator.computeDemandBetweenAirports(fromAirport, highPopToAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       val lowPopDemand = DemandGenerator.computeDemandBetweenAirports(fromAirport, lowPopToAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       
       highPopDemand(ECONOMY).should(be > lowPopDemand(ECONOMY))
       highPopDemand(BUSINESS).should(be > lowPopDemand(BUSINESS))
       highPopDemand(FIRST).should(be > lowPopDemand(FIRST))
    }
    "Generate more demand with higher pop from airports".in {
       val highPopulation = 10000000
       val lowPopulation = highPopulation / 2
       val income = 50000
       val toAirport = Airport("", "", "", latitude= 0, longitude = 0, "A", "", "", size = 3, baseIncome = income, basePopulation = highPopulation, 0, id = 1)
       val highPopFromAirport = Airport("", "", "", latitude = 0, longitude = 180, "B", "", "", size = 3, baseIncome = income, basePopulation = highPopulation, 0, id = 2)
       val lowPopFromAirport =  Airport("", "", "", latitude = 0, longitude = 180, "B", "", "", size = 3, baseIncome = income, basePopulation = lowPopulation, 0, id = 3)
      
       //val totalWorldPower = fromAirport.power + highPopToAirport.power + lowPopToAirport.power
       val highPopDemand = DemandGenerator.computeDemandBetweenAirports(highPopFromAirport, toAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       val lowPopDemand = DemandGenerator.computeDemandBetweenAirports(lowPopFromAirport, toAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       
       highPopDemand(ECONOMY).should(be > lowPopDemand(ECONOMY))
       highPopDemand(BUSINESS).should(be > lowPopDemand(BUSINESS))
       highPopDemand(FIRST).should(be > lowPopDemand(FIRST))
    }
    "Generate more demand with higher income from airports".in {
       val population = 10000000
       val highIncome = 50000
       val lowIncome = 10000
       val fromAirport = Airport("", "", "", latitude= 0, longitude = 0, "A", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 1)
       val highAirport = Airport("", "", "", latitude = 0, longitude = 180, "B", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 2)
       val lowAirport =  Airport("", "", "", latitude = 0, longitude = 180, "B", "", "", size = 3, baseIncome = lowIncome, basePopulation = population, 0, id = 3)
      
       val totalWorldPower = fromAirport.power + highAirport.power + lowAirport.power
       val highDemand = DemandGenerator.computeDemandBetweenAirports(fromAirport, highAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       val lowDemand = DemandGenerator.computeDemandBetweenAirports(fromAirport, lowAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       
       highDemand(ECONOMY).should(be > lowDemand(ECONOMY))
       highDemand(BUSINESS).should(be > lowDemand(BUSINESS))
       highDemand(FIRST).should(be > lowDemand(FIRST))
    }
    "Generate more demand with higher income from toAirports".in {
       val population = 10000000
       val highIncome = 50000
       val lowIncome = 10000
       val toAirport = Airport("", "", "", latitude= 0, longitude = 0, "A", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 1)
       val highAirport = Airport("", "", "", latitude = 0, longitude = 180, "B", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 2)
       val lowAirport =  Airport("", "", "", latitude = 0, longitude = 180, "B", "", "", size = 3, baseIncome = lowIncome, basePopulation = population, 0, id = 3)
      
       //val totalWorldPower = fromAirport.power + highAirport.power + lowAirport.power
       val highDemand = DemandGenerator.computeDemandBetweenAirports(highAirport, toAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       val lowDemand = DemandGenerator.computeDemandBetweenAirports(lowAirport, toAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       
       highDemand(ECONOMY).should(be > lowDemand(ECONOMY))
       highDemand(BUSINESS).should(be > lowDemand(BUSINESS))
       highDemand(FIRST).should(be > lowDemand(FIRST))
    }
    "Generate higher first class and business class ratio for higher income airports".in {
       val population = 10000000
       val highIncome = 50000
       val lowIncome = 30000
       
       val fromHighAirport = Airport("", "", "", latitude = 0, longitude = 180, "B", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 2)
       val fromLowAirport =  Airport("", "", "", latitude = 0, longitude = 180, "B", "", "", size = 3, baseIncome = lowIncome, basePopulation = population, 0, id = 3)
       val toAirport = Airport("", "", "", latitude= 0, longitude = 0, "A", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 1)
      
       val highDemand = DemandGenerator.computeDemandBetweenAirports(fromHighAirport, toAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       val lowDemand = DemandGenerator.computeDemandBetweenAirports(fromLowAirport, toAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       
       val totalHighDemand = highDemand(ECONOMY) + highDemand(BUSINESS) + highDemand(FIRST)
       val totalLowDemand = lowDemand(ECONOMY) + lowDemand(BUSINESS) + lowDemand(FIRST)
       
       (highDemand(ECONOMY).toDouble / totalHighDemand).should(be < (lowDemand(ECONOMY).toDouble / totalLowDemand)) //high income should have relatively lower economy ratio
       (highDemand(BUSINESS).toDouble / totalHighDemand).should(be > (lowDemand(BUSINESS).toDouble / totalLowDemand)) //high income should have relatively higher business ratio
       (highDemand(FIRST).toDouble / totalHighDemand).should(be > (lowDemand(FIRST).toDouble / totalLowDemand)) //high income should have relatively higher first ratio
    }
    "Generate more passenger for shorter routes".in {
      val population = 10000000
       val highIncome = 50000
       val fromAirport = Airport("", "", "", latitude= 0, longitude = 0, "A", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 1)
       val closeAirport = Airport("", "", "", latitude = 0, longitude = 10, "B", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 2)
       val farAirport =  Airport("", "", "", latitude = 0, longitude = 180, "B", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 3)
      
       val closeDemand = DemandGenerator.computeDemandBetweenAirports(fromAirport, closeAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       val farDemand = DemandGenerator.computeDemandBetweenAirports(fromAirport, farAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       
       closeDemand.total.should(be > farDemand.total)
       closeDemand(ECONOMY).should(be > farDemand(ECONOMY))
       closeDemand(BUSINESS).should(be > farDemand(BUSINESS))
       closeDemand(FIRST).should(be > farDemand(FIRST))
    }
    "Generate more passenger for domestic routes".in {
      val population = 10000000
       val highIncome = 50000
       val fromAirport = Airport("", "", "", latitude= 0, longitude = 0, "A", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 1)
       val toDomesticAirport = Airport("", "", "", latitude = 0, longitude = 10, "A", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 2)
       val toInternationalAirport =  Airport("", "", "", latitude = 0, longitude = 10, "B", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 3)
      
       val domesticDemand = DemandGenerator.computeDemandBetweenAirports(fromAirport, toDomesticAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       val internationalDemand = DemandGenerator.computeDemandBetweenAirports(fromAirport, toInternationalAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       
       domesticDemand.total.should(be > internationalDemand.total)
    }
    "Generate higher first class and business class ratio for business passengers".in {
       val population = 10000000
       val highIncome = 50000
       
       val fromAirport = Airport("", "", "", latitude= 0, longitude = 0, "A", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 1)
       val toAirport = Airport("", "", "", latitude = 0, longitude = 180, "B", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 2)
       
       val businessDemand = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       val touristDemand = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, DEFAULT_RELATIONSHIP, PassengerType.TOURIST)
       
       val totalBusinessDemand = businessDemand(ECONOMY) + businessDemand(BUSINESS) + businessDemand(FIRST)
       val totalTouristDemand = touristDemand(ECONOMY) + touristDemand(BUSINESS) + touristDemand(FIRST)
       
       (businessDemand(ECONOMY).toDouble / totalBusinessDemand).should(be < (touristDemand(ECONOMY).toDouble / totalTouristDemand)) //business passenger should have relatively lower economy ratio
       (businessDemand(BUSINESS).toDouble / totalBusinessDemand).should(be > (touristDemand(BUSINESS).toDouble / totalTouristDemand)) //business passenger should have  should have relatively higher business ratio
       (businessDemand(FIRST).toDouble / totalBusinessDemand).should(be > (touristDemand(FIRST).toDouble / totalTouristDemand)) //business passenger should have  should have relatively higher first ratio
    }
    "Generate higher ratio of tourist in higher income from Airport".in {
      val population = 10000000
       val highIncome = 50000
       val lowIncome = 30000
       
       val fromHighAirport = Airport("", "", "", latitude = 0, longitude = 180, "B", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 2)
       val fromLowAirport =  Airport("", "", "", latitude = 0, longitude = 180, "B", "", "", size = 3, baseIncome = lowIncome, basePopulation = population, 0, id = 3)
       val toAirport = Airport("", "", "", latitude= 0, longitude = 0, "A", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 1)
      
       val highBusinessDemand = DemandGenerator.computeDemandBetweenAirports(fromHighAirport, toAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       val highTouristDemand = DemandGenerator.computeDemandBetweenAirports(fromHighAirport, toAirport, DEFAULT_RELATIONSHIP, PassengerType.TOURIST)
       
       val lowBusinessDemand = DemandGenerator.computeDemandBetweenAirports(fromLowAirport, toAirport, DEFAULT_RELATIONSHIP, PassengerType.BUSINESS)
       val lowTouristDemand = DemandGenerator.computeDemandBetweenAirports(fromLowAirport, toAirport, DEFAULT_RELATIONSHIP, PassengerType.TOURIST)
       
       println((highTouristDemand.total.toDouble / highBusinessDemand.total) + " : " + (lowTouristDemand.total.toDouble / lowBusinessDemand.total))
       (highTouristDemand.total.toDouble / highBusinessDemand.total).should(be > lowTouristDemand.total.toDouble / lowBusinessDemand.total)
    }
    "Generate demand based on country relationships".in {
       val population = 10000000
       val highIncome = 50000
       
       val fromAirport = Airport("", "", "", latitude = 0, longitude = 180, "B", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 2)
       val toAirport = Airport("", "", "", latitude= 0, longitude = 0, "A", "", "", size = 3, baseIncome = highIncome, basePopulation = population, 0, id = 1)
      
       val demandBusiness = scala.collection.mutable.Map[Int, LinkClassValues]()
       val demandTourist = scala.collection.mutable.Map[Int, LinkClassValues]()
       var relationship = -4
       demandBusiness(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.BUSINESS)
       demandTourist(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.TOURIST)
       
       relationship = -3
       demandBusiness(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.BUSINESS)
       demandTourist(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.TOURIST)
       
       relationship = -2
       demandBusiness(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.BUSINESS)
       demandTourist(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.TOURIST)
       
       relationship = -1
       demandBusiness(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.BUSINESS)
       demandTourist(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.TOURIST)
       
       relationship = 0
       demandBusiness(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.BUSINESS)
       demandTourist(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.TOURIST)
       
       relationship = 1
       demandBusiness(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.BUSINESS)
       demandTourist(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.TOURIST)
       
       relationship = 2
       demandBusiness(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.BUSINESS)
       demandTourist(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.TOURIST)
       
       relationship = 3
       demandBusiness(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.BUSINESS)
       demandTourist(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.TOURIST)
       
       relationship = 4
       demandBusiness(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.BUSINESS)
       demandTourist(relationship) = DemandGenerator.computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.TOURIST)
       
       assert(demandBusiness(-4).total == 0)
       assert(demandTourist(-4).total == 0)
       assert(demandBusiness(-3).total == 0)
       assert(demandTourist(-3).total == 0)
       
       for (relationship <- -3 until 4) {
         assert(demandBusiness(relationship).total < demandBusiness(relationship + 1).total)
         assert(demandTourist(relationship).total < demandTourist(relationship + 1).total)
       }
    }
  }
}
