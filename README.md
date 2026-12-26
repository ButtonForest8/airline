# Free Market Airlines

An open-source airline management game and independent fork of Airline Club, with expanded financial simulation.

The original upstream project is available at https://github.com/patsonluk/airline. Its live sites are not deployments of this fork.

![Screenshot 1](https://user-images.githubusercontent.com/2895902/74759887-5a966380-522e-11ea-9e54-2252af63d5ea.gif)
![Screenshot 2](https://user-images.githubusercontent.com/2895902/74759902-6124db00-522e-11ea-9f81-8b4af7f7027e.gif)
![Screenshot 3](https://user-images.githubusercontent.com/2895902/74759935-739f1480-522e-11ea-9323-e84095177d5a.gif)



## Local preview

For a no-install visual tour of the new screens, open [feature-preview.html](./feature-preview.html) directly in a browser. Its controls are illustrative only and do not connect to the game.

You need Java 17 and a local MySQL-compatible database. Docker with the Compose plugin is one way to start MySQL 5.7 with development-only credentials; an already-running local MySQL or MariaDB server also works when configured for the game.

1. Start the database from the repository root and wait for it to become healthy:

   ```sh
   docker compose up -d --wait db
   ```

2. On the first run only, initialize the database and reference data, then publish the data module for the web app:

   ```sh
   (cd airline-data && java -jar ../sbt-launch.jar "runMain com.patson.init.MainInit")
   java -jar sbt-launch.jar "project airlineData" publishLocal
   ```

   Initialization can take a while. Run `MainInit` from `airline-data` because it reads reference files relative to that directory.

3. Optional: to advance the game, start the simulation in a terminal:

   ```sh
   java -jar sbt-launch.jar "project airlineData" "runMain com.patson.MainSimulation"
   ```

   For a UI-only preview, skip this step; the simulation is a separate process.

   To advance exactly one cycle and exit instead of starting the recurring simulation:

   ```sh
   java -jar sbt-launch.jar "project airlineData" "runMain com.patson.MainSingleCycle"
   ```

   This runs the normal cycle and post-cycle jobs, increments the saved cycle, then exits. It permanently changes the selected database; do not run it if you only want to inspect the UI.

4. Start the website:

   ```sh
   java -jar sbt-launch.jar "project airlineWeb" run
   ```

5. Open [http://localhost:9000](http://localhost:9000), register an account, and create an airline. Maps use MapLibre GL JS with OpenFreeMap vector tiles, so no Google Maps key or account is required. The public OpenFreeMap service requires visible map-data attribution, has no SLA, and may change its service terms; use a hosted tile provider or self-hosted tiles for a production deployment that needs guaranteed availability.

After pulling or making changes under `airline-data`, run the `publishLocal` command from step 2 again and restart the website and simulation. A website left running across a publish can fail with `NoClassDefFoundError`.

Stop the web process with Ctrl-C (and the simulation too, if you started it). `docker compose down` stops MySQL but preserves its named data volume, so your game is still there next time. The Compose credentials are for local development only.

Optional: airport image search and password-reset email need additional Google/API configuration; they are not required for a basic preview.

### Existing database update: corporate bonds

Fresh databases create the corporate bond table, track net bond proceeds in cash flow, and use the required market-rate precision during initialization. For an existing database, run this once from the repository root before starting the application; it adds missing bond columns, including the per-bond auto-renew setting:

```sh
java -jar sbt-launch.jar "project airlineData" "runMain com.patson.patch.CorporateBondPatcher"
```

Bond auto-renewal can be enabled per bond from the financing screen. At maturity, the game attempts to refinance the face value at the then-current market yield and deducts the new underwriting fee; if the market will not underwrite the issue, the bond matures normally and principal is repaid.

## Starting capital

A new airline starts with $20M in cash, plus $0.2M for every point of difficulty (0 to 100) of its headquarters airport. That covers a first small aircraft and its routes; growth beyond that is meant to come from bonds, shares, bank loans and leases. A tutorial leads to the Financing page after the first route and explains when borrowing pays. The amounts are in `airline-web/app/models/Profile.scala`.

Aircraft models with few aircraft flying are discounted, by up to 20% when there are none. The discount shrinks to nothing as the number approaches 100 to 1,000, depending on the type, and is updated every simulated week. The limit is `MAX_PRICE_DISCOUNT_PERCENTAGE` in `AirplaneModelSimulation.scala`.

## Credit ratings and covenants

Every airline has a credit rating from AAA to CCC, shown on the financing screen. It sets the interest rate on new loans and bonds and how much lenders will advance. Interest is SOFR plus a spread for the rating, from 0.6 points at AAA to 9.5 at CCC (banks ask 15% less than bondholders), plus smaller premiums for term and issue size.

- **Scorecard:** leverage (debt including leases / EBITDAR) 30%, profitability 20%, size 20%, interest cover 15% and liquidity 15%, on annualized results of the latest half year. The one-off cost of opening routes is left out.
- **Ceilings:** B without positive earnings, B+ with less than 13 weeks of results, BB+ below $100M and BBB+ below $1B of yearly revenue, CCC when out of cash or in default.
- **Reviews:** every 4 weeks, one notch at a time, or two when the numbers are far off. New debt is priced at the weaker of the published rating and what the numbers would say after borrowing.

Covenants are optional promises that take a share off the credit spread, so they save the most for weak airlines.

| Covenant | Saves | Effect |
| --- | --- | --- |
| Loan: leverage cap | 15% of spread | Tested every 13 weeks, with 35% headroom at signing |
| Loan: minimum cash | 10% | Tested every 13 weeks |
| Bond: debt limit | 12% | No new loans or bonds that take leverage above the limit |
| Bond: payout limit | 8% | No dividends or buybacks above 2.5x leverage |
| Bond: no new bank loans | 10% | Until the bond is repaid |

Two more choices are made when issuing a bond:

- **Callable:** adds 0.1 points plus 8% of the spread to the yield. Once two fifths of the term have passed, the bond can be redeemed for half a year's coupon, falling to nothing at maturity. Before that, and at any time for a bond that is not callable, redeeming costs a make-whole payment: the remaining interest and principal discounted at SOFR + 0.5%, less the principal.
- **Junior:** ranks behind all other debt and adds 0.5 points plus half the spread. Only half of it (and of its coupon) counts as debt in the rating, leverage covenants and debt limits, and it may be issued while a loan covenant is in breach. Terms are 5 or 7 years, without covenants, up to 15% of the airline's assets.

The Bonds tab draws the yield curve of senior and junior bonds for the amount, call right and covenants chosen, also while the market is closed. It also shows how the market arrives at its capacity: a share of the airline's assets that depends on the rating, plus two years of operating profit, less existing debt including leases. When nothing can be issued it lists every reason.

A failed loan test costs 0.5% of the outstanding loan, raises its rate by 1% (up to 3%) and stops new debt (except junior bonds) and payouts until the airline meets the limit again. From the third failed test the loan is in default, and the bank takes its money back if the airline can afford it. A warning is logged 4 weeks ahead of a test. The debt and payout limits on bonds are suspended while the airline is investment grade (BBB- or better).

Loans can be repaid early for at most 1%. Bonds issued before call terms were a choice stay callable at any time. Existing databases are updated on start.

## Insolvency

When cash does not cover the week, running costs are paid first, then rent, bank loans, bonds, claims of former lessors and junior bonds. What is not paid stays owed at 10% interest a year and is paid as soon as there is cash. The Insolvency tab of the financing page shows it with a countdown.

- **Lessors** take an airplane back after 8 weeks without full rent. They keep the deposit and claim the early termination fee.
- **Other creditors** go to court after 13 weeks. So do suppliers, once negative cash exceeds 4 weeks of revenue (at least $5M).
- **While payments are overdue** there are no new loans, leases, dividends or buybacks. Shares and junior bonds can still be sold. After 4 weeks the airline counts as in default and heads for a CCC rating.

Going to court puts the airline under **bankruptcy protection**; it can also file for it itself. Old debts then stand still without interest, negative cash becomes a debt, and leased airplanes can be handed back without paying the fee, which is added to the old debts. New rent and running costs still have to be paid.

After 4 weeks creditors can vote on a **restructuring plan**: how much debt to keep, over 3, 5 or 7 years, and how many shares creditors get. Banks rank first, then bondholders, lessors and suppliers, then junior bondholders. A plan passes if

- every group gets 10% more than in a liquidation, or is repaid in full,
- creditors get at least as large a share of the airline as the share of debt written off (at most 95%),
- cash lasts for 26 weeks at the rate of the last 4 weeks, and
- the new debt is not more than the airline is worth (6 years of cash flow, or its liquidation value).

Without a plan after 52 weeks, or if suppliers run out of patience again, the airline is **liquidated**, and the player starts over with fresh starting cash. That is the same as liquidating it from the Office. A court protects an airline only once every 104 weeks. The numbers are in `model/bank/Insolvency.scala`. Existing databases are updated on start.

## Fleet variety

There is no limit on how many airplane families an airline operates. Variety costs money instead: the maintenance cost of every airplane is multiplied by 0.4 + 0.1 per family + 0.02 per model, counting everything in the fleet, leased airplanes included. A single model gives the lowest factor, 0.52. The hangar shows the weekly cost of the current variety, and the purchase and lease screens show what a new family or model would add. The factors are in `AirplaneMaintenanceUtil.scala`.

## Aircraft prices

Prices are based on manufacturer list prices, reduced with size to what airlines really pay: unchanged up to 45 seats, then falling towards 45% of list for the biggest jets. This is what lets leased and loan-financed aircraft make money. `AirplaneSizeEconomicsSpec` checks the margins of owned, leased and loan-financed aircraft.

Ordering several aircraft of one model at once gives a volume discount on the whole order: 0.4% for every aircraft after the first, up to 20% with 51. It adds to the favorite model and preferred supplier discounts. A model in low demand is delivered faster, but no longer sold cheaper.

An existing database keeps its old prices until you run this from the repository root, with the website and simulation stopped. It also revalues the aircraft that airlines already own by the same factor. Signed leases keep their rent. It is safe to run more than once:

```sh
java -jar sbt-launch.jar "project airlineData" "runMain com.patson.init.AirplanePricePatcher"
```

## Aircraft leasing

Popular Airbus and Boeing types (the A320 and A330-300 / A330-900neo / A350 families, and the 737, 787 and 777-300ER) can be leased as well as bought.

- **Terms:** 2, 5 or 8 years. Annual rent is SOFR plus 5% of what the lessor pays for the aircraft (the shop price less the full 20% volume discount), with a premium of 2.25 points on 2-year and 0.75 points on 5-year leases.
- **Cost up front:** a refundable deposit of 13 weeks' rent. Lessors have aircraft on hand, so delivery takes only 2 to 4 weeks, depending on the type.
- **Early termination:** 35% of the remaining rent, with a minimum of 4 weeks' rent. The aircraft must be off its routes first.
- **Renewal:** auto renew can be toggled per aircraft or for all. It applies only while the aircraft is in good condition and the airline's cash balance is not negative.
- **Accounting:** follows IFRS 16, with a right-of-use asset and lease liability on the balance sheet, and depreciation and interest on the income statement. The income statement can also be shown the pre-IFRS 16 way. Free cash flow is after all lease payments, so lease liabilities are not deducted again as debt in the equity valuation.

Leased aircraft cannot be sold or replaced. No patcher is needed for an existing database: the lease table and columns are added automatically without resetting game data.

Selling an owned aircraft returns 80% of the lower of its depreciated value and its book value (that value scaled by the price paid), so buying at a discount and selling straight back loses money.

## Existing database update: alliance simulation tables

For an existing database, run this once from the repository root before advancing a simulation cycle. It creates any missing alliance mission and statistics tables without dropping existing data:

```sh
java -jar sbt-launch.jar "project airlineData" "runMain com.patson.patch.AllianceSchemaPatcher"
```

The single-cycle runner is not transactional: if a cycle fails partway through, earlier simulation stages may already have written data even though the cycle counter did not advance. Fix the reported error before trying again, and keep a database backup before resuming.

### Existing database update: equity market

For an existing database, run this from the repository root before starting the application. It creates the equity listing, price-history, and corporate-action tables and adds equity financing to cash-flow records without resetting game data. The patcher is safe to rerun after upgrades to add the new ticker and DCF-history fields:

```sh
java -jar sbt-launch.jar "project airlineData" "runMain com.patson.patch.EquityMarketPatcher"
```

The equity screen models an IPO with a 20% initial public float and a 5% underwriting fee, follow-on offerings with a 2.5% fee, and per-share dividends or public-float buybacks subject to cash and earnings limits. IPO pricing uses a simple perpetuity DCF of annualized free cash flow, weighted average cost of capital, and the residual after interest-bearing debt. The simulated SOFR informs the cost of equity and debt; the UI shows the DCF inputs, WACC, and the cash-flow history used. Cash plus operating assets provide an asset-value floor, and at least 13 weekly records are required before annualizing FCF for the DCF. Tickers are unique and contain 1-5 letters. Listed share prices move toward the DCF equity value per share each cycle with bounded market shocks. Market-cap and firm-value rankings include listed airlines only. Shares are held by a modeled outside investor pool; player-to-player stock trading is not implemented.

Two rules give selling shares a price:

- **Founder's wealth** is the value of the player's own shares plus all dividends paid on them. It is shown on the financing screen and has its own ranking. Unlisted airlines take part with their estimated equity value. Selling shares raises market capitalization but not the founder's wealth.
- **Waiting time:** new shares can be sold 26 weeks after the IPO or the previous issue.

Rebuilding an airline repays its bonds, including the early redemption premium, and buys out outside shareholders at the current share price. It is refused if selling everything does not raise enough.

### Existing database update: accounting statements

For an existing database, run this once from the repository root before using the Office financial statements. It adds the financing and fuel-hedge columns without resetting game data:

```sh
java -jar sbt-launch.jar "project airlineData" "runMain com.patson.patch.AccountingStatementsPatcher"
```

The Office statements are IFRS-inspired rather than a complete IFRS implementation. Aircraft are capitalized at purchase consideration, disposal gains/losses compare proceeds with carrying value, bond issuance costs are amortized into effective interest expense, and cash flows are grouped into operating, investing, and financing activities. Previously saved periods cannot be fully reclassified where the game did not retain the underlying loan-proceeds events; complete loan financing detail is available for cycles recorded after this update.

The Oil screen calls legacy fixed-volume oil contracts **jet fuel swaps** and shows a maturity curve. Each quote is the average spot price expected over the life of the swap, plus a risk spread, so the curve slopes down when fuel is expensive and up when it is cheap. This is a simplified in-game curve, not a live commodity-market feed.

## Route forecast

The planning panel shows a weekly forecast with 70%, 85% and 100% of the seats filled. `LinkForecast.scala` in `airline-web` gets the amounts from `LinkSimulation` itself, so a change to the cost formulas there shows up in the forecast after `publishLocal`. Two things differ from a route's weekly result: delays are an average instead of a draw, and overtime pay at the base is included. Demand is not predicted. Without an assigned aircraft it shows one new aircraft, bought or leased.

## World economy and news

The World page replaces the Olympics. `WorldEconomy.scala` in `airline-data` holds the state of a week and everything that follows from it:

- **Phases:** growth, sometimes a boom, a slowdown, usually a recession (rarely a financial crisis), and recovery. A round takes four to five years on average. New worlds start in normal growth.
- **Demand and fares:** 1% of activity moves business demand by 1.4%, tourist demand by 1% and the income per ticket by 0.45%. The latter (`fareLevel`) stands for discounts, so nobody has to reprice routes. It matters most, as popular routes have far more demand than seats.
- **Oil and interest:** the price that oil returns to follows activity. So does the rate that SOFR heads for. Lenders ask for an extra margin in bad times, and investors for a higher return on shares.
- **Surprises:** oil shortage, oil glut, health scare or travel fever, together about four in ten years, never two at once and never in the first half year of a world. Oil shortages and health scares do not start during a recession or crisis.
- **Seasons:** at most 4% up or down, and they average out over a year.

`NewsSimulation.scala` writes one or two headlines a week. Real events come first, including late payments, bankruptcies, liquidations, share listings and big rating changes of players' airlines with at least $100 million in yearly revenue. No airline is ever made up. Harmless filler comes from `airline-data/src/main/resources/news-headlines.txt`, one headline per line.

Existing games get the tables `world_economy` and `news` when the updated simulation or website starts. The old Olympics tables are no longer used, and are left as they are. The fuel inventory policies now shield from 60%, 40% or 15% of price changes instead of 90%, 50% or 20%, so that oil prices and fuel swaps matter. Older policies get the new share of the same option.

## Tutorials and finance terms

The tutorial cards are in `airline-web/public/html/tutorial.html`, and `checkTutorial` in `prompt.js` decides when each one appears. A card is shown once per airline; "Reset Tutorials" in the Office shows them again.

Finance terms are explained in `airline-web/public/javascripts/glossary.js`. A label in a statement or on the financing screen that is listed under `labels` gets a dotted line and an explanation by itself. Elsewhere, add `data-term="<key>"` to the element.

## Banners
Self notes, too much trouble for other people to set it up right now. Just do NOT enable the banner. (disabled by default, to enable change `bannerEnabled` in `application.conf`

For the banners to work properly, need to setup google photo API. Download the oauth json and put it under airline-web/conf. Then run the app, the log should show an oauth url, use it, then it should generate a token under airline-web/google-tokens. Now for server deployment, copy the oauth json `google-oauth-credentials.json` to `conf` AND the google-tokens (as folder) to the root of `airline-web`. 


## Attribution
1. Some icons by [Yusuke Kamiyamane](http://p.yusukekamiyamane.com/). Licensed under a [Creative Commons Attribution 3.0 License](http://creativecommons.org/licenses/by/3.0/)
1. Corporate tax rates by country from the [Tax Foundation](https://taxfoundation.org/)
1. Flag icons by [famfamfam](https://github.com/legacy-icons/famfamfam-flags)
