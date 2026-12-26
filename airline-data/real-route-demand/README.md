# Real route demand: what is still unadjusted

Demand between two airports is at least a third of the real number of travelers, see
[RealRouteDemand.scala](../src/main/scala/com/patson/model/RealRouteDemand.scala). It never lowers the formula's demand.

## From flights to journeys

Most statistics count passengers per flight ([flight-passengers.csv](flight-passengers.csv), with the source of every route). Someone who flies
Stavanger-Oslo-Tromso is on two flights, and never counts as Stavanger-Tromso. Used as demand, that would only make the hubs of the real world
work. So [convert_to_journeys.py](convert_to_journeys.py) takes the people who change planes off the flights of each hub, and spreads them over
the city pairs they could have traveled between. The game reads the result,
[real-journeys.csv](../src/main/resources/real-journeys.csv). Run the script again after changing any of the files here.

- [transfer-shares.csv](transfer-shares.csv) has the share of passengers who change planes at each airport. Only the ones marked "published" come
  from airports or studies, the others are my estimates. Airports that are not listed have no transfers.
- [transfer-shares-norway.csv](transfer-shares-norway.csv) has real shares per domestic route, from Statistics Norway table 08509 (2019).
- How transfers are split over city pairs is a guess, based on population, income, detour, relationship and whether there are nonstop flights.
- US domestic data already counts whole journeys. National totals that were spread by the formula are left as they are.
- The numbers called "real" below are passengers on flights, so they are too high for hubs.

This is the list of what that does not cover, as of 2026-12-27.

All numbers are weekly round trips. One passenger in the game is a round trip, so yearly passengers in both directions
/ 104 is the real number, and / 312 is a third of it. "Game" is the demand of the formula alone, over all domestic routes.
Statistics from airports often count a domestic passenger twice (departure and arrival), halve those first.

## Domestic demand is too high

Left alone on purpose, as real data only raises demand.

| Country | Game | Real | Game / real |
|---|---|---|---|
| Germany | 409,000 | 128,000 | 3.2 |
| Romania | 17,300 | 7,800 | 2.2 |
| Poland | 31,400 | 17,400 | 1.8 |
| United Kingdom | 310,000 | 181,000 | 1.7 |
| France | 357,000 | 209,000 | 1.7 |
| Austria | 5,000 | 3,400 | 1.5 |

- Netherlands (6,300), Belgium (6,200) and Hungary (1,300): Eurostat lists no domestic routes for them at all.
- Nigeria (55,600): about as high as real traffic, if the published total counts passengers twice.
- Above a third but not above real traffic: US, Mexico, Switzerland, Ireland, Brazil, Italy, India, China. Probably fine.
- Japan (721,000): only 13 routes have data. They add up to 439,000, the national total was not checked.

## Domestic demand is probably too low

- Uzbekistan: game 650. Airports count 2.5 million domestic passengers a year, so a third is about 4,000.
- Most of Alaska and northern Canada, Svalbard, and parts of Indonesia and the Pacific: airports with population 0 in the game get no
  demand, with or without data. 97 airports in Canada, 47 in the US.
- Routes of 50 km or less get no demand.
- Small airports missing from the game or without data in Sweden, Finland, Denmark, India and Colombia.

## Not checked, no usable numbers found

- Formula only: Kazakhstan, Morocco, Algeria, Egypt, Tanzania, Tunisia, Papua New Guinea, Pakistan, Iran, Iraq, Bangladesh, Myanmar,
  Venezuela, Ukraine, Czechia, Cuba, and most other countries that are not in the file.
- National total only, no routes: Canada (44.4 million passengers a year, the game is at about a third) and Russia (84.7 million, about 60%).
  Remote routes there may still be far too low.
- China: about 40% of real traffic in total, single routes not checked.
- Argentina: probably close to a third, the national total was not confirmed.
- South Korea: only Jeju-Gimpo has data, derived from seats.

## Weak data in the file

- Routes with a source starting with "Estimate from" only have a real national total (Indonesia, Vietnam, Malaysia, Philippines, Saudi Arabia,
  South Africa, Kenya, Ethiopia, Nepal, New Zealand, Peru, Bolivia, part of Thailand). In countries with known routes, the same method put a
  bit under half of the traffic on the right route. Greenland is estimated from airport totals.
- The New Zealand total is from 2016. Norway, and some other European routes, are from 2019.
- Mexico, Japan, Taiwan, Chile, Ecuador, Mongolia, Hawaii and Alaska, and the busiest Thai routes come from tables on Wikipedia.

## International demand

8,558 routes have data: Europe (to everywhere), the US, India, Brazil and Colombia, plus the busiest routes of Taipei and Bangkok and a few of
the busiest in the world. On those routes the formula has 41% of the passengers on real flights. Countries at -3 or worse in the relationship
table still have no traffic between them.

- Not covered: Australia, New Zealand, China, most of Asia, the Middle East and Africa, except their routes to the places above. Canada and Latin
  America outside Brazil and Colombia only have their routes to the US and Europe.
- Australia publishes every city pair ("International Airlines - Traffic by City Pairs" on data.gov.au), but the site is down until 4 January 2027.
- Too high, left alone on purpose: short routes between big rich cities, such as Amsterdam-London (35,000, real 17,000) and Frankfurt-London
  (27,000, real 15,000), and Argentina as a whole (about 1.5 times real traffic).
- 674 routes, mostly from the UK, are from 2019, as Eurostat has no newer numbers.
- Holiday routes get as many business travelers as tourists, as the statistics don't tell them apart.
- Nine routes are derived from seats at 85% load (source "OAG seats"). Indian data is by city, so London means Heathrow and so on.
- Airports missing from the game, such as Tulum and the old airports of Istanbul and Berlin, lose their traffic, or have it moved to the new airport.

## Next steps

1. Add Australian international routes when data.gov.au is back.
2. Make it easier to scale a route up to 10-20 weekly flights. That is very difficult in one negotiation now, but almost necessary with
   this demand. See [NegotiationUtil.scala](../../airline-web/app/controllers/NegotiationUtil.scala): every 3 extra flights add 1 to the difficulty,
   and every flight above the threshold of the base level adds 1.5 to 2 more. Low base levels have low thresholds (short domestic: 4 + 2.5 per level).
3. Check the profits of an airline based in a boosted country, such as Vietnam or New Zealand. Only an Oslo airline was simulated.
