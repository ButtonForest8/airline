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

Stop the web process with Ctrl-C (and the simulation too, if you started it). `docker compose down` stops MySQL but preserves its named data volume, so your game is still there next time. The Compose credentials are for local development only.

Optional: Elasticsearch 7.x is needed for flight search. Airport image search and password-reset email need additional Google/API configuration; they are not required for a basic preview.

### Existing database update: corporate bonds

Fresh databases create the corporate bond table, track net bond proceeds in cash flow, and use the required market-rate precision during initialization. For an existing database, run this once from the repository root before starting the application; it adds missing bond columns, including the per-bond auto-renew setting:

```sh
java -jar sbt-launch.jar "project airlineData" "runMain com.patson.patch.CorporateBondPatcher"
```

Bond auto-renewal can be enabled per bond from the financing screen. At maturity, the game attempts to refinance the face value at the then-current market yield and deducts the new underwriting fee; if the market will not underwrite the issue, the bond matures normally and principal is repaid.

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

### Existing database update: accounting statements

For an existing database, run this once from the repository root before using the Office financial statements. It adds the financing and fuel-hedge columns without resetting game data:

```sh
java -jar sbt-launch.jar "project airlineData" "runMain com.patson.patch.AccountingStatementsPatcher"
```

The Office statements are IFRS-inspired rather than a complete IFRS implementation. Aircraft are capitalized at purchase consideration, disposal gains/losses compare proceeds with carrying value, bond issuance costs are amortized into effective interest expense, and cash flows are grouped into operating, investing, and financing activities. Previously saved periods cannot be fully reclassified where the game did not retain the underlying loan-proceeds events; complete loan financing detail is available for cycles recorded after this update.

The Oil screen calls legacy fixed-volume oil contracts **jet fuel swaps** and shows an indicative maturity curve based on simulated spot, carry, and a maturity risk spread. This is a simplified in-game curve, not a live commodity-market feed.

## Cloudflare deployment

This project is not a Worker that can be deployed by simply connecting this repository to Workers Builds. It is a Scala/Play JVM application plus a separate MySQL database and a stateful Pekko simulation process.

Cloudflare **Containers** can run Linux applications such as a Java app, but require a Worker to start and route requests to the container, and are available on a Workers Paid plan. A Cloudflare deployment would still need:

- A container image and a Worker/Container gateway for the Play web app.
- A MySQL database reachable by the app. Hyperdrive is a Worker binding; this Java process cannot use that binding directly. Cloudflare D1 is SQLite and is not a drop-in replacement for this application's MySQL JDBC database.
- A safe scheduled simulation design. `MainSingleCycle` now runs one full cycle and exits, but it does not yet use a database lock or idempotency key. A Cloudflare schedule must prevent retries or overlapping triggers from advancing the shared cycle twice. Cloudflare's Cron Container example is designed for short-lived tasks, so first measure whether one complete cycle fits the platform's limits.
- A replacement or reconfiguration for Pekko remoting: the current simulation and web processes assume localhost networking, which will not work unchanged across separate hosted containers.

So, yes, Cloudflare Containers may be a future hosting option, but connecting Git alone and scheduling a couple of jobs is not enough. For the quickest deployment of the current code, use a JVM-capable container host or VM with a managed MySQL database; Cloudflare can still provide DNS/CDN/proxying. For Containers, first build and test the app image and one-cycle job, then add a Worker gateway and Cron Trigger. See Cloudflare's [Containers](https://developers.cloudflare.com/containers/), [Cron Container example](https://developers.cloudflare.com/containers/examples/cron/), [Workers limits](https://developers.cloudflare.com/workers/platform/limits/), [Hyperdrive](https://developers.cloudflare.com/hyperdrive/), and [Git integration](https://developers.cloudflare.com/workers/ci-cd/builds/git-integration/) documentation.

## Banners
Self notes, too much trouble for other people to set it up right now. Just do NOT enable the banner. (disabled by default, to enable change `bannerEnabled` in `application.conf`

For the banners to work properly, need to setup google photo API. Download the oauth json and put it under airline-web/conf. Then run the app, the log should show an oauth url, use it, then it should generate a token under airline-web/google-tokens. Now for server deployment, copy the oauth json `google-oauth-credentials.json` to `conf` AND the google-tokens (as folder) to the root of `airline-web`. 


## Attribution
1. Some icons by [Yusuke Kamiyamane](http://p.yusukekamiyamane.com/). Licensed under a [Creative Commons Attribution 3.0 License](http://creativecommons.org/licenses/by/3.0/)
1. Corporate tax rates by country from the [Tax Foundation](https://taxfoundation.org/)
1. Flag icons by [famfamfam](https://github.com/legacy-icons/famfamfam-flags)
