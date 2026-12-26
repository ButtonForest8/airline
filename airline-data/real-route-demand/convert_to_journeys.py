"""
Turns passengers per flight (flight-passengers.csv) into passengers per whole journey (real-journeys.csv in the resources of the game).

Flight statistics count someone who flies Stavanger-Oslo-Tromso on both flights, and never as Stavanger-Tromso. With such numbers as demand,
only the hubs of the real world would work in the game. So this takes the people who change planes off the flights of each hub, and spreads them
over the cities they could have traveled between. Every city keeps its number of travelers.

Needs numpy, and two exports from the database of the game:
  select iata, latitude, longitude, country_code, airport_size, income, population from airport          > airports.tsv
  select country_1, country_2, relationship from country_mutual_relationship                             > relationships.tsv
Usage: python3 convert_to_journeys.py airports.tsv relationships.tsv
"""
import collections
import csv
import os
import sys

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
OUTPUT = os.path.join(HERE, "../src/main/resources/real-journeys.csv")
MIN_ANNUAL_PASSENGERS = 1300  # less than this is no demand in the game after rounding

MIN_DISTANCE = 250  # km, nobody changes planes for less
MAX_DETOUR = 2.0
MAX_DISTANCE_TO_HUB = 12000

# All flights of airports in these countries are in the data. Hubs elsewhere also get passengers from cities that are not listed
COMPLETE_COUNTRIES = set("NO SE DK FI IS DE FR NL BE CH AT ES PT IT GR IE GB PL LV BR CO IN".split())


def read(name, delimiter=","):
    with open(name, encoding="utf-8", newline="") as file:
        return list(csv.DictReader(file, delimiter=delimiter, quoting=csv.QUOTE_NONE))


def is_whole_journey(source):
    """National totals were spread by the formula of the game, and the US airfare report leaves out people who change planes"""
    return source.startswith("Estimate from") or "airfare" in source


airports = [a for a in read(sys.argv[1], "\t") if a["iata"] and int(a["population"]) > 0]
iatas = [a["iata"] for a in airports]
index = {iata: i for i, iata in enumerate(iatas)}
countries = np.array([a["country_code"] for a in airports])
sizes = np.array([float(a["airport_size"]) for a in airports])
incomes = np.array([float(a["income"]) for a in airports])
incomes = np.where(incomes > 50000, 50000 + (incomes - 50000) / 3, np.where(incomes < 30000, 30000 - (30000 - incomes) * 0.3, incomes))
# only the square root, as small places depend the most on hubs
power = np.sqrt(np.array([float(a["population"]) for a in airports]) * incomes) * np.exp(0.15 * sizes)
latitude, longitude = (np.radians([float(a[key]) for a in airports]) for key in ("latitude", "longitude"))
position = np.c_[np.cos(latitude) * np.cos(longitude), np.cos(latitude) * np.sin(longitude), np.sin(latitude)]

country_names = sorted(set(countries))
relationships = {(r["country_1"], r["country_2"]): int(r["relationship"]) for r in read(sys.argv[2], "\t")}
relationship_table = np.array([[5 if a == b else relationships.get((a, b), 0) for b in country_names] for a in country_names])
country_index = np.array([country_names.index(c) for c in countries])

shares = {r["airport"]: float(r["share"]) for r in read(os.path.join(HERE, "transfer-shares.csv"))}
norway_shares = {(r["hub"], r["other_airport"]): float(r["share"]) for r in read(os.path.join(HERE, "transfer-shares-norway.csv"))}

rows = read(os.path.join(HERE, "flight-passengers.csv"))
flights = {frozenset((r["airport_1"], r["airport_2"])): float(r["annual_passengers"]) for r in rows}
legs = collections.defaultdict(dict)
for r in rows:
    if not is_whole_journey(r["source"]):
        a, b, passengers = r["airport_1"], r["airport_2"], float(r["annual_passengers"])
        if a in index and b in index:
            legs[a][b] = legs[b][a] = passengers


def transfer_share(hub, other):
    """share of the passengers between the airports who change planes at the hub"""
    if countries[index[hub]] == "NO" and countries[index[other]] == "NO":
        return norway_shares.get((hub, other), 0)
    return shares.get(hub, 0)


def distances(from_indices, to_indices):
    return np.arccos(np.clip(position[from_indices] @ position[to_indices].T, -1, 1)) * 6371


def spread_transfers(hub):
    """the passengers who change planes at the hub, by flight and by the journeys that they really make"""
    transfers = {other: passengers * transfer_share(hub, other) * (1 - transfer_share(other, hub) / 2) for other, passengers in legs[hub].items()}
    transfers = {other: passengers for other, passengers in transfers.items() if passengers > 0}
    if len(transfers) < 2:
        return {}, []
    h = index[hub]
    listed = [index[other] for other in transfers]
    others = []
    if countries[h] not in COMPLETE_COUNTRIES:
        near = distances([h], range(len(airports)))[0] < MAX_DISTANCE_TO_HUB
        others = [i for i in range(len(airports)) if near[i] and i != h and iatas[i] not in legs[hub] and relationship_table[country_index[h], country_index[i]] > -3
                  and sizes[i] >= (3 if countries[i] == countries[h] else 5)]
    cities = np.array(listed + others)
    count = len(listed)

    direct = distances(cities, cities)
    to_hub = distances(cities, [h])[:, 0]
    with np.errstate(divide="ignore", invalid="ignore"):
        detour = np.nan_to_num((to_hub[:, None] + to_hub[None, :]) / direct, nan=9, posinf=9)
    weight = np.outer(power[cities], power[cities]) * np.exp(-3 * (detour - 1))
    weight[(direct < MIN_DISTANCE) | (detour > MAX_DETOUR)] = 0
    relationship = relationship_table[np.ix_(country_index[cities], country_index[cities])]
    weight *= np.select([relationship <= -3, relationship == -2, relationship == -1, relationship == 0, relationship == 1, relationship == 2], [0, 0.1, 0.2, 0.5, 0.8, 1.2], 2)
    weight *= np.where(countries[cities][:, None] == countries[cities][None, :], 2, 1)
    place = {iatas[city]: i for i, city in enumerate(cities)}
    for a, i in place.items():  # people rarely change planes if they can fly nonstop
        for b, passengers in legs[a].items():
            if b in place:
                weight[i, place[b]] *= 0.1 if passengers > 300000 else 0.35
    weight[count:, count:] = 0

    # scale until the journeys of every city add up to its transfers. Cities that are not listed are about as popular as the others
    wanted = np.array(list(transfers.values()))
    if weight.sum() == 0:
        return {}, []
    factor = np.ones(len(cities)) / np.sqrt(weight.sum() / wanted.sum())
    for _ in range(200):
        total = factor[:count] * (weight[:count] @ factor)
        factor[:count] *= np.sqrt(np.minimum(1e6, wanted / np.where(total > 0, total, np.inf)))
        factor[count:] = np.exp(np.average(np.log(np.maximum(factor[:count], 1e-30)), weights=wanted))
    journeys = factor[:, None] * weight * factor[None, :]
    placed = np.minimum(wanted, journeys[:count].sum(axis=1))
    pairs = np.argwhere(np.triu(journeys, 1) > 50)
    return dict(zip(transfers, placed)), [(iatas[cities[a]], iatas[cities[b]], journeys[a, b]) for a, b in pairs]


result = collections.defaultdict(float, flights)
for hub in sorted(set(shares) | {hub for hub, _ in norway_shares}):
    if hub in legs:
        removed, journeys = spread_transfers(hub)
        for other, passengers in removed.items():
            result[frozenset((hub, other))] -= passengers
        for a, b, passengers in journeys:
            result[frozenset((a, b))] += passengers

lines = sorted((*sorted(pair), round(passengers)) for pair, passengers in result.items() if passengers >= MIN_ANNUAL_PASSENGERS)
with open(OUTPUT, "w", encoding="utf-8") as file:
    file.write("airport_1,airport_2,annual_passengers\n")
    file.writelines(f"{a},{b},{passengers}\n" for a, b, passengers in lines)
print(f"{len(lines)} routes, {sum(flights.values()) / 1e6:.0f} million passengers on flights became {sum(line[2] for line in lines) / 1e6:.0f} million on journeys")
