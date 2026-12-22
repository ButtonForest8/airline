package controllers;

import com.patson.data.AirlineSource;
import com.patson.data.AirportSource;
import com.patson.data.AllianceSource;
import com.patson.data.CountrySource;
import com.patson.model.Airline;
import com.patson.model.Airport;
import com.patson.model.Alliance;
import com.patson.model.Country;
import com.patson.util.AirlineCache;
import org.apache.http.HttpHost;
import org.elasticsearch.ElasticsearchException;
import org.elasticsearch.ElasticsearchStatusException;
import org.elasticsearch.action.admin.indices.delete.DeleteIndexRequest;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.action.search.SearchRequest;
import org.elasticsearch.action.search.SearchResponse;
import org.elasticsearch.action.update.UpdateRequest;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestHighLevelClient;
import org.elasticsearch.client.indices.CreateIndexRequest;
import org.elasticsearch.client.indices.GetIndexRequest;
import org.elasticsearch.index.query.*;
import org.elasticsearch.index.reindex.DeleteByQueryRequest;
import org.elasticsearch.rest.RestStatus;
import org.elasticsearch.search.SearchHit;
import org.elasticsearch.search.builder.SearchSourceBuilder;
import org.elasticsearch.search.fetch.subphase.highlight.HighlightBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import scala.Option;
import scala.collection.JavaConverters;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

public class SearchUtil {
	private final static Logger logger = LoggerFactory.getLogger(SearchUtil.class);
	private static final List<String> INDEXES = Arrays.asList("airports", "countries", "zones", "airlines", "alliances");
	private static final long RETRY_INTERVAL_NANOS = TimeUnit.MINUTES.toNanos(1);
	private static final long CONNECT_WAIT_SECONDS = 2;

	/**
	 * Elasticsearch is optional. Everything that writes to it runs on this single thread, in order, so a missing or slow
	 * server never fails or delays the caller. The thread ends when idle, so it does not outlive a dev mode reload.
	 */
	private static final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), runnable -> {
		Thread thread = new Thread(runnable, "search-index");
		thread.setDaemon(true);
		return thread;
	});
	static {
		worker.allowCoreThreadTimeOut(true);
	}

	/** Indexes that missed a write or were only partly built, rebuilt on the next connection. Only used on the worker thread */
	private static final Set<String> staleIndexes = new HashSet<>();
	/** Whether Elasticsearch was reachable, with all indexes in place, when last used */
	private static volatile boolean ready = false;
	/** Why Elasticsearch is unavailable, to log each reason once and not on every retry. Null if it is available */
	private static Class<?> unavailableReason = null;
	private static Long lastAttempt = null;

	private interface IndexOperation {
		void run(RestHighLevelClient client) throws IOException;
	}

	/**
	 * If Elasticsearch is not ready, try to connect again, at most once per retry interval.
	 * @return the attempt, or null if none was started
	 */
	private static synchronized Future<?> tryConnect() {
		if (ready || (lastAttempt != null && System.nanoTime() - lastAttempt < RETRY_INTERVAL_NANOS)) {
			return null;
		}
		lastAttempt = System.nanoTime();
		return worker.submit(SearchUtil::checkIndexes);
	}

	/**
	 * Whether searches can be sent to Elasticsearch. A search that triggers a connection attempt waits for it briefly
	 */
	private static boolean isReady() {
		Future<?> attempt = tryConnect();
		if (attempt != null) {
			try {
				attempt.get(CONNECT_WAIT_SECONDS, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} catch (ExecutionException | TimeoutException e) {
				logger.debug("Search indexes are not ready yet", e);
			}
		}
		return ready;
	}

	/**
	 * Build the indexes that are missing or stale. Only runs on the worker thread
	 */
	private static void checkIndexes() {
		try (RestHighLevelClient client = getClient()) {
			for (String index : INDEXES) {
				if (staleIndexes.contains(index) || !isIndexExist(client, index)) {
					logger.info("Initializing ES " + index);
					staleIndexes.add(index); //stays stale if this fails half way
					initIndex(client, index);
					staleIndexes.remove(index);
				}
			}
			if (!ready) {
				markAvailable();
			}
		} catch (Exception e) {
			markUnavailable(e);
		}
	}

	private static void initIndex(RestHighLevelClient client, String index) throws IOException {
		switch (index) {
			case "airports": initAirports(client); break;
			case "countries": initCountries(client); break;
			case "zones": initZones(client); break;
			case "airlines": initAirlines(client); break;
			case "alliances": initAlliances(client); break;
			default: throw new IllegalArgumentException("Unknown index " + index);
		}
	}

	private static synchronized void markAvailable() {
		ready = true;
		unavailableReason = null;
		logger.info("Elasticsearch is available, search is enabled");
	}

	private static synchronized void markUnavailable(Exception e) {
		ready = false;
		Throwable cause = e;
		while (cause.getCause() != null && cause.getCause() != cause) {
			cause = cause.getCause();
		}
		if (cause.getClass() != unavailableReason) {
			unavailableReason = cause.getClass();
			logger.warn("Search is disabled and returns no results, as Elasticsearch (localhost:9200) cannot be used: " + cause
					+ ". The rest of the site is not affected. Search turns on by itself once Elasticsearch is available.");
		} else {
			logger.debug("Elasticsearch is still unavailable", e);
		}
	}

	/**
	 * Queue a change to an index. Never throws: if it cannot be written, the index is rebuilt from the database later
	 */
	private static void write(String index, IndexOperation operation) {
		tryConnect();
		worker.execute(() -> {
			if (!ready) {
				staleIndexes.add(index);
				return;
			}
			try (RestHighLevelClient client = getClient()) {
				operation.run(client);
			} catch (Exception e) {
				staleIndexes.add(index);
				markUnavailable(e);
			}
		});
	}

	private static <T> List<T> searchFailed(Exception e) {
		if (e instanceof ElasticsearchStatusException) { //the server is up, but rejected this search
			logger.warn("Search failed: " + e);
			if (((ElasticsearchStatusException) e).status() == RestStatus.NOT_FOUND) {
				worker.execute(SearchUtil::checkIndexes);
			}
		} else {
			markUnavailable(e);
		}
		return Collections.emptyList();
	}

	public static void main(String[] args) throws Exception {
		init();
//		search("new");
	}


	/**
	 * Rebuild all indexes
	 */
	public static void init() throws Exception {
		worker.submit(() -> {
			staleIndexes.addAll(INDEXES);
			checkIndexes();
		}).get();
		if (!ready) {
			throw new IOException("Search indexes were not built, see the warning above");
		}
		System.out.println("ES DONE");
	}

	private static boolean isIndexExist(RestHighLevelClient client, String indexName) throws IOException {
		GetIndexRequest request = new GetIndexRequest(indexName);
		return client.indices().exists(request, RequestOptions.DEFAULT);
	}

	private static void recreateIndex(RestHighLevelClient client, String indexName) throws IOException {
		if (isIndexExist(client, indexName)) {
			client.indices().delete(new DeleteIndexRequest(indexName), RequestOptions.DEFAULT);
		}
		client.indices().create(new CreateIndexRequest(indexName), RequestOptions.DEFAULT); //explicitly, as there might be nothing to add
	}

	private static void initAirports(RestHighLevelClient client) throws IOException {
		recreateIndex(client, "airports");

		List<Airport> airports = JavaConverters.asJava(AirportSource.loadAllAirports(false, false));
		System.out.println("loaded " + airports.size() + " airports");

		//RestHighLevelClient client = getClient();
		int count = 0;
		for (Airport airport : airports) {
			Map<String, Object> jsonMap = new HashMap<>();
			jsonMap.put("airportId", airport.id());
			jsonMap.put("airportIata", airport.iata());
			jsonMap.put("airportCity", airport.city());
			jsonMap.put("airportPower", airport.power());
			jsonMap.put("countryCode", airport.countryCode());
			jsonMap.put("airportName", airport.name());
			IndexRequest indexRequest = new IndexRequest("airports").source(jsonMap);
			client.index(indexRequest, RequestOptions.DEFAULT);

			if ((++ count) % 100 == 0) {
				System.out.println("indexed " + count + " airports");
			}

		}

	}

	private static void initCountries(RestHighLevelClient client) throws IOException {
		recreateIndex(client, "countries");

		List<Country> countries = JavaConverters.asJava(CountrySource.loadAllCountries());
		System.out.println("loaded " + countries.size() + " countries");

		for (Country country : countries) {
			Map<String, Object> jsonMap = new HashMap<>();
			jsonMap.put("countryName", country.name());
			jsonMap.put("countryCode", country.countryCode());
			jsonMap.put("population", country.airportPopulation());
			IndexRequest indexRequest = new IndexRequest("countries").source(jsonMap);
			client.index(indexRequest, RequestOptions.DEFAULT);
		}

	}

	private static void initZones(RestHighLevelClient client) throws IOException {
		recreateIndex(client, "zones");

		Map<String, String> zones = new HashMap<>();
		zones.put("AS", "Asia");
		zones.put("OC", "Oceania");
		zones.put("AF", "Africa");
		zones.put("EU", "Europe");
		zones.put("NA", "North America");
		zones.put("SA", "South America");

		for (Map.Entry<String, String> entry : zones.entrySet()) {
			String zone = entry.getKey();
			String zoneName = entry.getValue();
			Map<String, Object> jsonMap = new HashMap<>();
			jsonMap.put("zone", zone);
			jsonMap.put("zoneName", zoneName);
			IndexRequest indexRequest = new IndexRequest("zones").source(jsonMap);
			client.index(indexRequest, RequestOptions.DEFAULT);
		}
	}

	private static void initAirlines(RestHighLevelClient client) throws IOException {
		recreateIndex(client, "airlines");

		List<Airline> airlines = JavaConverters.asJava(AirlineSource.loadAllAirlines(false));
		System.out.println("loaded " + airlines.size() + " airlines");


		for (Airline airline : airlines) {
			Map<String, Object> jsonMap = new HashMap<>();
			jsonMap.put("airlineId", airline.id());
			jsonMap.put("airlineName", airline.name());
			jsonMap.put("airlineCode", airline.getAirlineCode());
			jsonMap.put("previousNames", JavaConverters.asJava(airline.previousNames()));
			IndexRequest indexRequest = new IndexRequest("airlines").id(String.valueOf(airline.id())).source(jsonMap);
			client.index(indexRequest, RequestOptions.DEFAULT);
		}
	}

	public static void addAirline(Airline airline) {
		write("airlines", client -> {
			Map<String, Object> jsonMap = new HashMap<>();
			jsonMap.put("airlineId", airline.id());
			jsonMap.put("airlineName", airline.name());
			jsonMap.put("airlineCode", airline.getAirlineCode());
			jsonMap.put("previousNames", JavaConverters.asJava(airline.previousNames()));
			IndexRequest indexRequest = new IndexRequest("airlines").id(String.valueOf(airline.id())).source(jsonMap);
			logger.info("Indexing new doc " + jsonMap);
			client.index(indexRequest, RequestOptions.DEFAULT);
			logger.info("Added airline " + airline + " to ES");
		});
	}

	public static void updateAirline(Airline airline) {
		write("airlines", client -> {
			SearchRequest searchRequest = new SearchRequest("airlines");
			SearchSourceBuilder searchSourceBuilder = new SearchSourceBuilder();
			searchSourceBuilder.query(new TermQueryBuilder("airlineId", airline.id()));
			searchRequest.source(searchSourceBuilder);
			SearchResponse response = client.search(searchRequest, RequestOptions.DEFAULT);
			for (SearchHit hit : response.getHits()) {
				if (Integer.valueOf(airline.id()).equals(hit.getSourceAsMap().get("airlineId"))) { //double check
					logger.info("Updating airline " + hit);
					UpdateRequest request = new UpdateRequest("airlines", hit.getId());
					Map<String, Object> jsonMap = new HashMap<>();
					jsonMap.put("airlineId", airline.id());
					jsonMap.put("airlineName", airline.name());
					jsonMap.put("airlineCode", airline.getAirlineCode());
					jsonMap.put("previousNames", JavaConverters.asJava(airline.previousNames()));
					request.doc(jsonMap);
					client.update(request, RequestOptions.DEFAULT);
					logger.info("Updated to " + jsonMap);
				} else {
					logger.warn("Hit " + hit.getSourceAsMap() + " is not a match to airline ID " + airline.id());
				}
			}
			logger.info("Updated airline " + airline + " to ES");
		});
	}



	private static void initAlliances(RestHighLevelClient client) throws IOException {
		recreateIndex(client, "alliances");

		List<Alliance> alliances = JavaConverters.asJava(AllianceSource.loadAllAlliances(false));
		System.out.println("loaded " + alliances.size() + " alliances");


		for (Alliance alliance : alliances) {
			Map<String, Object> jsonMap = new HashMap<>();
			jsonMap.put("allianceId", alliance.id());
			jsonMap.put("allianceName", alliance.name());

			IndexRequest indexRequest = new IndexRequest("alliances").id(String.valueOf(alliance.id())).source(jsonMap);
			client.index(indexRequest, RequestOptions.DEFAULT);
		}
	}

	public static void addAlliance(Alliance alliance) {
		write("alliances", client -> {
			Map<String, Object> jsonMap = new HashMap<>();
			jsonMap.put("allianceId", alliance.id());
			jsonMap.put("allianceName", alliance.name());

			IndexRequest indexRequest = new IndexRequest("alliances").id(String.valueOf(alliance.id())).source(jsonMap);
			client.index(indexRequest, RequestOptions.DEFAULT);
			logger.info("Added alliance " + alliance + " to ES");
		});

	}

	public static void removeAlliance(int allianceId) {
		write("alliances", client -> {
			DeleteByQueryRequest request =	new DeleteByQueryRequest("alliances");
			request.setQuery(new TermQueryBuilder("allianceId", allianceId));
			request.setRefresh(true);

			client.deleteByQuery(request, RequestOptions.DEFAULT);
			logger.info("Removed alliance with id " + allianceId + " from ES");
		});
	}

	public static void refreshAlliances() {
		write("alliances", client -> {
			System.out.println("Refreshing ES alliances");
			initAlliances(client);
			logger.info("Refreshed ES alliances");
		});
	}


	private static final Pattern letterSpaceOnlyPattern = Pattern.compile("^[ A-Za-z]+$");

	public static List<AirportSearchResult> searchAirport(String input) {
		if (!letterSpaceOnlyPattern.matcher(input).matches()) {
			return Collections.emptyList();
		}
		if (!isReady()) {
			return Collections.emptyList();
		}

		try (RestHighLevelClient client = getClient()) {
			SearchRequest searchRequest = new SearchRequest("airports");
			SearchSourceBuilder searchSourceBuilder = new SearchSourceBuilder();


			QueryStringQueryBuilder multiMatchQueryBuilder = QueryBuilders.queryStringQuery(input + "*");
			multiMatchQueryBuilder.field("airportIata",5);
			multiMatchQueryBuilder.field("airportName",1);
			multiMatchQueryBuilder.field("airportCity",2);
			multiMatchQueryBuilder.defaultOperator(Operator.AND);
//			multiMatchQueryBuilder.fuzziness(Fuzziness.TWO);
//			multiMatchQueryBuilder.maxExpansions(100);
//			multiMatchQueryBuilder.prefixLength(10);
//			multiMatchQueryBuilder.tieBreaker(20);

			multiMatchQueryBuilder.type(MultiMatchQueryBuilder.Type.BEST_FIELDS);


			searchSourceBuilder.query(multiMatchQueryBuilder).size(100);

			searchRequest.source(searchSourceBuilder);
			SearchResponse response = client.search(searchRequest, RequestOptions.DEFAULT);

			List<AirportSearchResult> result = new ArrayList<>();
			for (SearchHit hit : response.getHits()) {
				Map<String, Object> values = hit.getSourceAsMap();

				Object powerObject = values.get("airportPower");
				long power = powerObject instanceof Integer ? (long) ((Integer)powerObject) : (Long) powerObject;
				AirportSearchResult searchResult = new AirportSearchResult((int) values.get("airportId"), (String) values.get("airportIata"), (String) values.get("airportName"), (String) values.get("airportCity"), (String) values.get("countryCode"), power, hit.getScore());
				result.add(searchResult);
			}

			Collections.sort(result);
			Collections.reverse(result);

			//System.out.println("done");
			return result;
		} catch (IOException | ElasticsearchException e) {
			return searchFailed(e);
		}

	}


	public static List<CountrySearchResult> searchCountry(String input) {
		if (!letterSpaceOnlyPattern.matcher(input).matches()) {
			return Collections.emptyList();
		}
		if (!isReady()) {
			return Collections.emptyList();
		}

		try (RestHighLevelClient client = getClient()) {
			SearchRequest searchRequest = new SearchRequest("countries");
			SearchSourceBuilder searchSourceBuilder = new SearchSourceBuilder();


			QueryStringQueryBuilder multiMatchQueryBuilder = QueryBuilders.queryStringQuery(input + "*");
			multiMatchQueryBuilder.field("countryCode",5);
			multiMatchQueryBuilder.field("countryName",1);
			multiMatchQueryBuilder.defaultOperator(Operator.AND);
//			multiMatchQueryBuilder.fuzziness(Fuzziness.TWO);
//			multiMatchQueryBuilder.maxExpansions(100);
//			multiMatchQueryBuilder.prefixLength(10);
//			multiMatchQueryBuilder.tieBreaker(20);

			multiMatchQueryBuilder.type(MultiMatchQueryBuilder.Type.BEST_FIELDS);


			searchSourceBuilder.query(multiMatchQueryBuilder).size(100);

			searchRequest.source(searchSourceBuilder);
			SearchResponse response = client.search(searchRequest, RequestOptions.DEFAULT);

			List<CountrySearchResult> result = new ArrayList<>();
			for (SearchHit hit : response.getHits()) {
				Map<String, Object> values = hit.getSourceAsMap();

				CountrySearchResult searchResult = new CountrySearchResult((String) values.get("countryName"), (String) values.get("countryCode"), (int) values.get("population"), hit.getScore());
				result.add(searchResult);
			}

			Collections.sort(result);
			Collections.reverse(result);

			//System.out.println("done");
			return result;
		} catch (IOException | ElasticsearchException e) {
			return searchFailed(e);
		}
	}

	public static List<ZoneSearchResult> searchZone(String input) {
		if (!letterSpaceOnlyPattern.matcher(input).matches()) {
			return Collections.emptyList();
		}
		if (!isReady()) {
			return Collections.emptyList();
		}

		try (RestHighLevelClient client = getClient()) {
			SearchRequest searchRequest = new SearchRequest("zones");
			SearchSourceBuilder searchSourceBuilder = new SearchSourceBuilder();


			QueryStringQueryBuilder multiMatchQueryBuilder = QueryBuilders.queryStringQuery(input + "*");
			multiMatchQueryBuilder.field("zone",10);
			multiMatchQueryBuilder.field("zoneName",2);
			multiMatchQueryBuilder.defaultOperator(Operator.AND);
//			multiMatchQueryBuilder.fuzziness(Fuzziness.TWO);
//			multiMatchQueryBuilder.maxExpansions(100);
//			multiMatchQueryBuilder.prefixLength(10);
//			multiMatchQueryBuilder.tieBreaker(20);

			multiMatchQueryBuilder.type(MultiMatchQueryBuilder.Type.BEST_FIELDS);


			searchSourceBuilder.query(multiMatchQueryBuilder).size(10);

			searchRequest.source(searchSourceBuilder);
			SearchResponse response = client.search(searchRequest, RequestOptions.DEFAULT);

			List<ZoneSearchResult> result = new ArrayList<>();
			for (SearchHit hit : response.getHits()) {
				Map<String, Object> values = hit.getSourceAsMap();

				ZoneSearchResult searchResult = new ZoneSearchResult((String) values.get("zoneName"), (String) values.get("zone"), hit.getScore());
				result.add(searchResult);
			}

			Collections.sort(result);
			Collections.reverse(result);

			//System.out.println("done");
			return result;
		} catch (IOException | ElasticsearchException e) {
			return searchFailed(e);
		}
	}

	public static List<AirlineSearchResult> searchAirline(String input) {
		if (!letterSpaceOnlyPattern.matcher(input).matches()) {
			return Collections.emptyList();
		}
		if (!isReady()) {
			return Collections.emptyList();
		}

		try (RestHighLevelClient client = getClient()) {
			SearchRequest searchRequest = new SearchRequest("airlines");
			SearchSourceBuilder searchSourceBuilder = new SearchSourceBuilder();


			QueryStringQueryBuilder multiMatchQueryBuilder = QueryBuilders.queryStringQuery(input + "*");
			multiMatchQueryBuilder.field("airlineName",5);
			multiMatchQueryBuilder.field("airlineCode",1);
			multiMatchQueryBuilder.field("previousNames",4);

			multiMatchQueryBuilder.defaultOperator(Operator.AND);
//			multiMatchQueryBuilder.fuzziness(Fuzziness.TWO);
//			multiMatchQueryBuilder.maxExpansions(100);
//			multiMatchQueryBuilder.prefixLength(10);
//			multiMatchQueryBuilder.tieBreaker(20);

			multiMatchQueryBuilder.type(MultiMatchQueryBuilder.Type.BEST_FIELDS);

			searchSourceBuilder.highlighter(new HighlightBuilder().field("previousNames"));
			searchSourceBuilder.query(multiMatchQueryBuilder).size(10);

			searchRequest.source(searchSourceBuilder);
			SearchResponse response = client.search(searchRequest, RequestOptions.DEFAULT);

			List<AirlineSearchResult> result = new ArrayList<>();
			for (SearchHit hit : response.getHits()) {
				Map<String, Object> values = hit.getSourceAsMap();
				Option<Airline> airlineOption = AirlineCache.getAirline((int) values.get("airlineId"), false);
				if (airlineOption.isDefined()) {
					AirlineSearchResult searchResult = new AirlineSearchResult(airlineOption.get(), hit.getScore(), hit.getHighlightFields().containsKey("previousNames"));
					result.add(searchResult);
				}
			}

			Collections.sort(result);
			Collections.reverse(result);

			//System.out.println("done");
			return result;
		} catch (IOException | ElasticsearchException e) {
			return searchFailed(e);
		}

	}

	public static List<AllianceSearchResult> searchAlliance(String input) {
		if (!letterSpaceOnlyPattern.matcher(input).matches()) {
			return Collections.emptyList();
		}
		if (!isReady()) {
			return Collections.emptyList();
		}

		try (RestHighLevelClient client = getClient()) {
			SearchRequest searchRequest = new SearchRequest("alliances");
			SearchSourceBuilder searchSourceBuilder = new SearchSourceBuilder();


			QueryStringQueryBuilder multiMatchQueryBuilder = QueryBuilders.queryStringQuery(input + "*");
			multiMatchQueryBuilder.field("allianceName",10);
			multiMatchQueryBuilder.defaultOperator(Operator.AND);
//			multiMatchQueryBuilder.fuzziness(Fuzziness.TWO);
//			multiMatchQueryBuilder.maxExpansions(100);
//			multiMatchQueryBuilder.prefixLength(10);
//			multiMatchQueryBuilder.tieBreaker(20);

			multiMatchQueryBuilder.type(MultiMatchQueryBuilder.Type.BEST_FIELDS);


			searchSourceBuilder.query(multiMatchQueryBuilder).size(10);

			searchRequest.source(searchSourceBuilder);
			SearchResponse response = client.search(searchRequest, RequestOptions.DEFAULT);

			List<AllianceSearchResult> result = new ArrayList<>();
			for (SearchHit hit : response.getHits()) {
				Map<String, Object> values = hit.getSourceAsMap();

				AllianceSearchResult searchResult = new AllianceSearchResult((int) values.get("allianceId"), (String) values.get("allianceName"), hit.getScore());
				result.add(searchResult);
			}

			Collections.sort(result);
			Collections.reverse(result);

			//System.out.println("done");
			return result;
		} catch (IOException | ElasticsearchException e) {
			return searchFailed(e);
		}
	}


	private static RestHighLevelClient getClient() {
		RestHighLevelClient client = new RestHighLevelClient(
				RestClient.builder(
						new HttpHost("localhost", 9200, "http"),
						new HttpHost("localhost", 9201, "http")));
		return client;
	}
}

class AirportSearchResult implements Comparable {
	private final long power;
	private int id;
	private String iata, name, city, countryCode;
	private double score;

	public AirportSearchResult(int id, String iata, String name, String city, String countryCode, long power, double score) {
		this.id = id;
		this.iata = iata;
		this.name = name;
		this.city = city;
		this.countryCode = countryCode;
		this.power = power;
		this.score = score;
	}

	public int getId() {
		return id;
	}

	public String getIata() {
		return iata;
	}

	public String getName() {
		return name;
	}

	public String getCity() {
		return city;
	}

	public String getCountryCode() {
		return countryCode;
	}

	public double getScore() {
		return score;
	}

	public long getPower() {
		return power;
	}

	@Override
	public int compareTo(Object o) {
		if (!(o instanceof AirportSearchResult)) {
			throw new IllegalArgumentException(o + " is not a " + AirportSearchResult.class.getSimpleName());
		}

		AirportSearchResult that = (AirportSearchResult) o;

		if (this.score != that.score) {
			return this.score < that.score ? -1 : 1;
		} else if (this.power != that.power){
			return this.power < that.power ? -1 : 1;
		} else {
			return this.iata.compareTo(that.iata);
		}
	}
}

class CountrySearchResult implements Comparable {
	private final String name, countryCode;
	private final double score;
	private final int population;

	public CountrySearchResult(String name, String countryCode, int population, double score) {
		this.name = name;
		this.countryCode = countryCode;
		this.population = population;
		this.score = score;
	}

	public String getName() {
		return name;
	}

	public String getCountryCode() {
		return countryCode;
	}

	public double getScore() {
		return score;
	}

	public int getPopulation() {
		return population;
	}

	@Override
	public int compareTo(Object o) {
		if (!(o instanceof CountrySearchResult)) {
			throw new IllegalArgumentException(o + " is not a " + CountrySearchResult.class.getSimpleName());
		}

		CountrySearchResult that = (CountrySearchResult) o;

		if (this.score != that.score) {
			return this.score < that.score ? -1 : 1;
		} else {
			return this.population - that.population;
		}
	}
}


class ZoneSearchResult implements Comparable {
	private final String name, zone;
	private final double score;

	public ZoneSearchResult(String name, String zone,  double score) {
		this.name = name;
		this.zone = zone;
		this.score = score;
	}

	public String getName() {
		return name;
	}

	public String getZone() {
		return zone;
	}

	public double getScore() {
		return score;
	}


	@Override
	public int compareTo(Object o) {
		if (!(o instanceof ZoneSearchResult)) {
			throw new IllegalArgumentException(o + " is not a " + ZoneSearchResult.class.getSimpleName());
		}

		ZoneSearchResult that = (ZoneSearchResult) o;

		if (this.score != that.score) {
			return this.score < that.score ? -1 : 1;
		} else {
			return this.name.compareTo(that.name);
		}
	}
}


class AirlineSearchResult implements Comparable {
	private final Airline airline;
	private final double score;
	private final boolean previousNameMatch;
	//private final int status;

	public AirlineSearchResult(Airline airline, double score, boolean previousNameMatch) {
		this.airline = airline;
		this.score = score;
		this.previousNameMatch = previousNameMatch;
		//this.status = status;
	}

	public Airline getAirline() {
		return airline;
	}

	public double getScore() {
		return score;
	}

	public boolean isPreviousNameMatch() {
		return previousNameMatch;
	}

	//	public int getStatus() {
//		return status;
//	}

	@Override
	public int compareTo(Object o) {
		if (!(o instanceof AirlineSearchResult)) {
			throw new IllegalArgumentException(o + " is not a " + AirlineSearchResult.class.getSimpleName());
		}

		AirlineSearchResult that = (AirlineSearchResult) o;

		if (this.score != that.score) {
			return this.score < that.score ? -1 : 1;
		} else {
			return that.airline.id() - this.airline.id();
		}
	}

	@Override
	public String toString() {
		return "AirlineSearchResult{" +
				"airline=" + airline +
				", score=" + score +
				'}';
	}
}

class AllianceSearchResult implements Comparable {
	private final String allianceName;
	private final double score;
	private final int allianceId;

	public AllianceSearchResult(int id, String name, double score) {
		this.allianceId = id;
		this.allianceName = name;
		this.score = score;
	}

	public String getAllianceName() {
		return allianceName;
	}

	public double getScore() {
		return score;
	}

	public int getAllianceId() {
		return allianceId;
	}

	@Override
	public int compareTo(Object o) {
		if (!(o instanceof AllianceSearchResult)) {
			throw new IllegalArgumentException(o + " is not a " + AllianceSearchResult.class.getSimpleName());
		}

		AllianceSearchResult that = (AllianceSearchResult) o;

		if (this.score != that.score) {
			return this.score < that.score ? -1 : 1;
		} else {
			return that.allianceId - this.allianceId;
		}
	}
}
