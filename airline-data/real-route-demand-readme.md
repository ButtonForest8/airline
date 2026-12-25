# Real route demand: what is still unadjusted

Domestic demand is at least a third of real traffic on the routes in
[real-route-passengers.csv](src/main/resources/real-route-passengers.csv), see
[RealRouteDemand.scala](src/main/scala/com/patson/model/RealRouteDemand.scala). It never lowers the formula's demand.
This is the list of what that does not cover, as of 2026-12-26.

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

Not adjusted anywhere. Only Europe was compared (7,130 airport pairs from Eurostat, including partners outside Europe):
real 10.5 million, game 4.5 million, so 43% overall. It is uneven: Norway about 19%, Spain about 27%, Germany about 79%.
RealRouteDemand skips pairs in different countries, so that check has to go when adding them.

## Next steps

1. Update international demand.
2. Then make it easier to scale a route up to 10-20 weekly flights. That is very difficult in one negotiation now, but almost necessary with
   this demand. See [NegotiationUtil.scala](../airline-web/app/controllers/NegotiationUtil.scala): every 3 extra flights add 1 to the difficulty,
   and every flight above the threshold of the base level adds 1.5 to 2 more. Low base levels have low thresholds (short domestic: 4 + 2.5 per level).
3. Check the profits of an airline based in a boosted country, such as Vietnam or New Zealand. Only an Oslo airline was simulated.
