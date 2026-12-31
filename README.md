<a id="top"></a>
<p align="center"><img src="docs/bilder/titel.webp" width="100%" alt="Three phones showing the portfolio, copytrading and the globe"></p>

<h1 align="center">Tryfolio</h1>

<p align="center">A practice portfolio with real market prices for Android, iPhone, iPad, Windows, macOS and Linux. Trade with virtual money, follow Congress and well-known investors, and learn how investing works.</p>

<p align="center"><a href="../../releases/latest"><b>Download the latest version</b></a></p>

Free and open source (AGPL), no sign-up, no ads, no tracking. All data stays on your device.

## Practice with real prices
<p align="center"><img src="docs/bilder/app/depot.webp" width="250" alt="Start page with the portfolio chart and positions"> <img src="docs/bilder/app/kaufen.webp" width="250" alt="Buy order screen with the number pad"></p>


- Virtual money at live prices for stocks, ETFs, bonds, currencies and crypto.
- Commodities carry drawn icons in their own colors (steel drum for oil, gold bar, wheat ear and more), index futures a neutral curve sign.
- Optional live stream from Yahoo (unofficial, off by default, switch under data sources).
- Security pages add short insight sentences from existing figures (52-week position, P/E against its own median, operating leverage, earnings surprises, largest segment), a line naming the likely cause of a strong daily move, and quarterly segment revenue and operating metrics from the latest 10-Q.
- Market, limit, stop and trailing stop orders, savings plans, dividends and taxes of 34 countries.
- The order sheet shows the portfolio before and after the trade: weight, sector and country share, dividend yield and estimated tax on a sale.
- German tax cards: advance lump sum (Vorabpauschale) per fund and withholding tax per country with the reclaimable part (W-8BEN switch for US stocks). Bookings export as CSV with tax.
- Watchlists, price alerts, options, knock-outs and your own risk rules.
- Watchlists keep your own order (drag to sort), show the figure you pick per list (change, amount, market cap) and can switch to cards. Each card draws the day's price course as a small line against the previous close. Expired options leave a list after three trading days, with a note.
- Alerts per security include an unusual-move alert (a percent threshold plus a multiple of the usual daily swing over 60 days) with a count of how often it would have fired in the last 250 trading days, and a cooldown for repeats.
- On Android, a notification offers snooze for 2 hours, mute, pause and re-arm. Quiet hours send alerts without sound, and a time-sensitive channel is available per security.
- A watchlist radar alerts on unusual moves of every watchlist value and bundles several into one notification. Reminders at a time you choose cover earnings, ex-dividend dates, large IPOs and Fed, ECB and inflation dates.
- Import of your real transactions from a broker export.
- Export with a password (AES-256-GCM, key from PBKDF2) or without. On Android and desktop, devices keep depots, settings and alerts in sync through a folder you choose (Syncthing, Nextcloud, iCloud Drive) with one encrypted file per device. No server, the app sends nothing itself.

## Security pages
<p align="center"><img src="docs/bilder/app/aktie.webp" width="250" alt="Security page with price, chart and your position"> <img src="docs/bilder/app/finanzen.webp" width="250" alt="Financials with revenue, profit and the way from revenue to profit"> <img src="docs/bilder/app/behoerden.webp" width="250" alt="Government money of a company with contracts, grants and the largest buyers"></p>


- Chart with indicators and drawing tools, financials, valuation models, analysts and options.
- Valuation against its own history and, for US stocks, against the median and rank of its SEC industry. The comparison of several stocks has a median column.
- Markers in the chart for splits, dividends, earnings, filings, insiders and analysts, off by default.
- The balance also counts analyst houses that recommend buying while cutting their own holding, and the reverse. A marker shows where an own import (FMP, EODHD) differs from the SEC.
- The explain assistant lists arguments for and against, then sums up in one sentence without a recommendation.
- The Wikipedia article of a company falls back to English when there is no German one.
- Bond sheets with convexity and the rating of the issuer country, own bonds also with G-spread, ISIN and WKN. ISINs of catalog stocks ship with the app, search takes ISIN and WKN.
- Background of US stocks: insiders, Congress trades, lobbying, litigation, auditors, patents, emissions and government money.
- New SEC warning signs: dilution (at-the-market programs that have ended drop out), letters from the SEC, calls to shareholders, trading suspensions and 6-K notices of foreign companies, terminated contracts (8-K 1.02) and new debt (8-K 2.03). Spin-offs (Form 10) and merger registrations (S-4, F-4) show next to takeovers. Keyword alerts for new SEC filings.
- New insiders (Form 3) and who is buying now, stakes from 13D and 13G in the connections with the intent of 13D holders, Form ADV figures of asset managers. Insider sales under a Rule 10b5-1 plan are marked. 13F positions filed later in an amendment (13F-HR/A, NEW HOLDINGS) are marked. US funds show the share of assets on loan (N-PORT).
- Connections between companies as a network, plus ownership, group and leadership as org charts.
- Export as image or PDF report, or copy a text dossier of key figures, signals and sources.
- Signal track record: how often the price moved in the direction of earlier insider purchases, insider sales and 8-K warning signs.
- Signal cluster: when three or more independent sources (insiders, 8-K warning signs, analyst changes, 13D, short interest, analyst firms against their own stake) point the same way within 30 days, a marker lists them. Serious warning signs at linked companies show in the connections.
- The network of effects looks through your ETFs and shows the exposure to single companies. The holder sheet shows how crowded a stock is among 13F filers.
- Empty revenue, profit, equity and debt of European companies are filled from their ESEF reports.

## Copytrading
<p align="center"><img src="docs/bilder/app/copytrading.webp" width="250" alt="Copytrading list with the latest trades of members of Congress"> <img src="docs/bilder/app/rangliste.webp" width="250" alt="Leaderboard of Congress members against the S&P 500"></p>


- Members of Congress, the US administration, UK MPs and 44 well-known investors with their 13F holdings.
- Trade day and filing day side by side, with a leaderboard against the S&P 500.
- Insider trades from the US and many other countries, with cluster buys and a simulator.
- Copy a person or strategy with an amount or as a savings plan.

## Markets
<p align="center"><img src="docs/bilder/app/heatmap.webp" width="250" alt="Markets heatmap of the largest stocks"> <img src="docs/bilder/app/stimmung.webp" width="250" alt="Sentiment gauges for US stocks"> <img src="docs/bilder/app/ausblick.webp" width="250" alt="Markets outlook with the expected Fed rate path"></p>


- Heatmap of the 500 largest companies, your portfolio or an index.
- Sentiment, early warning signs, outlook with rate paths, recession odds and an economic calendar.
- Movers, IPOs, earnings, dividends and stock splits with calendars. Futures on the S&P 500, Nasdaq 100, Russell 2000 and Dow, highlighted before the US open. Oil and gold futures, a Sectors row that leads to the S&P 500 sectors in Trends, an IPO filter by deal size and type and an earnings calendar by S&P 500, Nasdaq-100, watchlist or all.
- After earnings: opening gap, move after 7 and 30 days and revenue against the prior-year quarter. Analyst sheet with the price target history of the firms and the ratings per firm. Valuation sheet with bear, base and bull scenarios from the spread of past earnings growth. Trend regime in seven levels among the indicators. Discovery groups in the empty search.
- Latest news for each topic of the big picture (economy, rates, geopolitics, commodities, climate) and for each conflict, as for the breakthroughs.
- Live blog row for conflicts with a long-running blog (Ukraine, Iran and the Middle East): the latest five entries from ZDFheute, loaded on opening. The Guardian, NZZ and Al Jazeera appear as links to their live blogs on tap. A markets live blog (The Guardian business live and n-tv Der Börsen-Tag as time, headline and link, CNBC as link) also sits under the news on interest rates and the economy, under the biggest movers and in the calendar on the day of a Fed or ECB rate decision. Tariff terms are part of the economy news search.
- Trends tab with industries and themes by price change, P/E, dividend yield and breakthroughs. The eleven S&P 500 sectors are rows there, among them Technology, Financials and Health care.
- Bubble and bottom signs with a look back to 1929.
- Cycles tab with ten cycles (US economy, countries, Fed rates, credit, commodities, semiconductors, housing, inventories, capital spending, defense): running phase by a fixed rule, how long it has run against the median of past phases, signs of a change, affected stocks and dated events. Cyclical stocks show their cycle under the Lynch type.
- Early warning with credit spreads for AAA, BBB, high yield and CCC bonds and EIA inventories by calendar week, money market funds in dollar liquidity, yield curves of Sweden and Brazil, crypto volatility index DVOL.

## The world on a globe
<p align="center"><img src="docs/bilder/app/globus.webp" width="250" alt="3D globe coloured by the overall score of each country"> <img src="docs/bilder/app/boersen.webp" width="250" alt="Globe coloured by the daily change of each country's stock market"> <img src="docs/bilder/app/land.webp" width="250" alt="Country sheet with the overall score and key figures"></p>


- Score from 0 to 100 for every country and stock markets of 96 countries.
- Time slider back to 2000 and forward along the IMF forecast.
- Country sheet with economy, debt, risks, sanctions, political system and authorities as org charts.
- Chokepoints, conflicts since 1946 and your portfolio by country.

## The big picture
<p align="center"><img src="docs/bilder/app/lage.webp" width="250" alt="State of the world in six topics with the figures behind them"> <img src="docs/bilder/app/abhaengigkeiten.webp" width="250" alt="What a company lives on: revenue by segment and region"> <img src="docs/bilder/app/waswaere.webp" width="250" alt="What-if calculations for the portfolio"></p>


- State of the world in six topics with the figures behind them.
- What a company lives on and depends on: segments, regions, customers, raw materials, countries.
- What an event such as a blocked strait means for your holdings.
- What-if ranges for oil, copper and gold.

## Stock finder
<p align="center"><img src="docs/bilder/app/aktienfinder.webp" width="250" alt="Stock finder list with points for each stock"></p>


- Scores from 0 to 100 with adjustable weights, filters and 42 templates.
- Save your own filter sets and get an alert when a new stock matches.
- Search a single stock, scan for price patterns, use any ETF as the stock pool.
- Search ETF products by expense ratio, fund size, leverage, provider and distribution.
- Backtest against random portfolios and a radar for early signs.

## Portfolio analytics
<p align="center"><img src="docs/bilder/app/analytics.webp" width="250" alt="Portfolio tools in analytics"></p>


- Portfolio profile, returns, drawdown, Sharpe ratio, factor breakdown and monthly grid.
- Portfolio check, rebalancing, crash test and Monte Carlo simulations.
- Rebalancing with a free amount and a buy-only mode, a dividend projection with capped growth, and net shareholder yield (dividends plus buybacks minus new shares).
- Backtests of mixes with a margin section (margin call day, cure amount, forced sale, loan rate by basket currency), strategy tests, withdrawal plan and leverage simulator.
- 64 market sayings checked against data since 1928.

## Prediction markets
<p align="center"><img src="docs/bilder/app/grosse_wetten.webp" width="250" alt="Biggest bets on Polymarket in the last 24 hours"></p>


- Bets with practice money on Polymarket and Kalshi, plus Manifold and Metaculus for display.
- Biggest bets by topic and notable bets of successful traders.
- A row on the security page lists matching Polymarket markets for the stock and opens them in the prediction sheet.
- Notice for Germany: bets use practice money only. Real-money bets on Polymarket and Kalshi cannot be licensed in Germany (German Joint Gambling Authority, GGL).

## News and learning
<p align="center"><img src="docs/bilder/app/news.webp" width="250" alt="News feed by provider"> <img src="docs/bilder/app/rueckblick.webp" width="250" alt="Daily review with market and portfolio moves"> <img src="docs/bilder/app/wissen.webp" width="250" alt="Learning section with topics"></p>


- Headlines per market, stock, industry and theme, about 130 more feeds off until you switch them on, your own RSS feeds.
- Daily and weekly review with the day's winner, loser and next dates, notifications by type. Android can keep up to three prices in the notification bar (off by default), with the US session, a countdown to the open and a night price where the source has one. It can appear only during trading hours.
- A War tab and a War pill for war and armed conflicts, from feeds of BBC, The Guardian, DW, France 24, Sky News and tagesschau.de. These feeds are on by default and can be switched off one by one.
- Topic pills (including banks and analysis) filter the news list. Add a feed by the address of its site: the app looks for the feed link and common paths itself, and never works around a block.
- Reader mode names a bot check on a page instead of showing an empty reader. A switch hides promo headlines and counts them, ad hosts are blocked in the page view, and the source sheet can sort by rank.
- The daily review shows how unusual a move was against the usual daily swing and the kind of news behind it. Morning report and week preview as notifications, off by default.
- 20 learning topics with 206 lessons, offline, in German and English.

## Widgets and desktop
<p align="center"><img src="docs/bilder/app/widgets.webp" width="250" alt="Widgets for sectors, Congress by sector, signals of a stock and selling options"></p>


- 47 Android home screen widgets. The watchlist widget has a badge style, a figure per row, sparklines and a pre-market mark; the earnings widget can show your values, index members or the largest reports. App shortcuts open alerts, earnings dates and search.
- Desktop version for Windows, macOS and Linux with the same features.
- Light, dark and sepia themes. A portfolio moves between phone and computer as a file.

## Installation
Files are in the [latest release](../../releases/latest).

- Android 8.0 or later: `tryfolio-<version>.apk`
- Windows 10 and 11: `.msi` or the portable `.zip`
- Mac: `mac-arm64.zip` (Apple silicon) or `mac-x64.zip` (Intel)
- iPhone and iPad (iOS 15 or later): unsigned `.ipa`, install with SideStore, AltStore or Sideloadly
- Debian and Ubuntu: `.deb`, other Linux: `.tar.gz`

The Android package is signed with the project's key, the desktop packages and the iOS file are not signed. Windows asks via SmartScreen on first start ("More info", then "Run anyway"). On macOS, open the app once, then choose "Open Anyway" under System Settings, Privacy & Security.

<details>
<summary><b>Data sources</b></summary>

Yahoo Finance, Nasdaq, Kraken, Binance, CoinGecko, SEC EDGAR including Form ADV (IAPD), OpenFIGI, GLEIF, filings.xbrl.org, Wikidata, Wikipedia, Clerk of the US House of Representatives, Senate eFD, U.S. Office of Government Ethics, whitehouse.gov, UK Register of Members' Financial Interests, 13f.info, BaFin, Finansinspektionen, AMF, AFM, SIX Exchange Regulation, Nasdaq Nordic, Investegate, EU Transparency Register, USAspending.gov, FEC, openFDA, ClinicalTrials.gov, NHTSA, CPSC, CFPB, Federal Register, FINRA, Polymarket, Kalshi, Manifold, Metaculus, Natural Earth, IMF, World Bank, United Nations, CIA World Factbook, UCDP, OpenSanctions, UN Comtrade, GDACS, PortWatch, GDELT, NOAA, SMARD, BIS, ECB, Federal Reserve, FRED, Bank of England, Deutsche Bundesbank, Sveriges Riksbank, Tesouro Nacional, US Treasury, OFR, EIA, JODI, U.S. Geological Survey, Aswath Damodaran, Robert Shiller, Kenneth R. French, Cboe, CFTC, CNN Fear & Greed (off until you switch it on), alternative.me, AAII, Reddit, Hugging Face, tagesschau.de, Google News, CNBC, MarketWatch, BBC News, Stooq, Moscow Exchange, NSE and BSE India, Frankfurter, FMP logos, Tradestie, Hacker News, Mastodon, Bluesky, Deribit, DefiLlama and further feeds listed in `RssQuellen.kt` and `RssQuellenKrieg.kt`. Optional with your own key: Finnhub, Alpha Vantage, EODHD, Tiingo, Twelve Data, DeepL, CourtListener, USPTO. Explain assistant: Anthropic or any OpenAI-compatible provider.

Licences and credits are in [NOTICE](NOTICE).
</details>

## Disclaimer
- **Not affiliated.** Tryfolio is not affiliated with, endorsed by or connected to any data provider, exchange, authority, publisher or other service it uses or names. All names, trademarks and logos belong to their owners.
- **Terms of use.** Every source has its own terms. You are responsible for using each source in line with them. Sources whose terms restrict automated access are off until you switch them on and confirm.
- **Not investment advice.** The portfolio is virtual.
- **No warranty.** Data is provided as is by third parties and may be delayed, wrong, incomplete or stop working at any time. See [LICENSE](LICENSE), sections 15 and 16.

<details>
<summary><b>Disclaimer per source</b></summary>

Where nothing more is stated, see the provider's terms.

**Prices and market data**
- **Yahoo Finance** (Yahoo, Inc.): not affiliated. Yahoo!, Y! and Yahoo Finance are registered trademarks of Yahoo, Inc. Unofficial interface meant for web browsers. Yahoo does not allow redistribution of its data (help.yahoo.com/kb/SLN2352.html). Off until you confirm.
- **Nasdaq** (Nasdaq, Inc.): not affiliated, trademarks of Nasdaq, Inc. Unofficial web endpoint for the calendars. Its terms prohibit automated capture of data. Off until you confirm.
- **Cboe** (Cboe Global Markets): not affiliated, trademarks of Cboe Global Markets. Public data files for put/call ratios and VIX futures. Its terms allow personal non-commercial use. Kept in memory only. Off until you confirm.
- **Stooq** (Stooq): not affiliated, trademarks of Stooq. Unofficial web endpoint. Its terms do not allow redistribution of the data without its consent. Off until you confirm.
- **Moscow Exchange** (Moscow Exchange): not affiliated, trademarks of Moscow Exchange. Public interface with terms of use. Off until you confirm.
- **NSE India and BSE India** (National Stock Exchange of India, BSE Limited): not affiliated, trademarks of their owners. Unofficial web endpoints. The NSE terms prohibit systematic automated data collection. Off until you confirm.
- **OpenFIGI** (OpenFIGI): not affiliated. Official API for identifiers. Its terms allow free reproduction and distribution, without a key limited to 25 requests per minute.
- **Frankfurter** (Frankfurter): not affiliated. Open API for exchange rates, used as a fallback.
- **European Central Bank** (ECB): not affiliated. Official public data for rates, yield curves and inflation. Source named.

**News**
- **Google News** (Google): not affiliated, trademarks of Google. Public feed meant for personal feed readers for personal non-commercial use. Off until you confirm.
- **Publishers and news agencies** (CNBC, MarketWatch, BBC News, tagesschau.de, Reuters, AP, Bloomberg and the further feeds in `RssQuellen.kt`): not affiliated, names and logos belong to the publishers. Public feeds. The app shows the headline, the excerpt from the feed and the link. Rights stay with the publishers, see their terms.
- **Favicons of news sites**: loaded from the publisher's site, trademarks of the publishers.

**Authorities and open data**
- **SEC EDGAR** (U.S. Securities and Exchange Commission): not affiliated. Official public records of the US government. The SEC fair access rules apply.
- **Congress and administration filings** (Clerk of the US House of Representatives, Senate eFD, U.S. Office of Government Ethics, whitehouse.gov): not affiliated. Official public records. Under 5 U.S.C. § 13107 they must not be used for commercial purposes, for credit ratings or for soliciting money.
- **UK Register of Members' Financial Interests** (UK Parliament): not affiliated. Open data under the Open Parliament Licence v3.0.
- **13f.info**: not affiliated. Public site with 13F filings, own terms apply.
- **BaFin** (Bundesanstalt für Finanzdienstleistungsaufsicht): not affiliated. Official public register. Use with the source line "© Bundesanstalt für Finanzdienstleistungsaufsicht / www.bafin.de".
- **Finansinspektionen, AMF, AFM, SIX Exchange Regulation, Nasdaq Nordic** (the authorities and exchanges of Sweden, France, the Netherlands, Switzerland and the Nordic and Baltic states): not affiliated, trademarks of their owners. Public registers fetched on your device for personal use. The AMF short positions are open data under the Licence Ouverte 2.0.
- **Investegate**: not affiliated. UK director dealings, fetched on your device for personal use after a one-time confirmation as a private investor.
- **EU Transparency Register, TED, EU Financial Transparency System** (European Commission): not affiliated. Open data, reuse under Commission Decision 2011/833/EU, the EU budget data under CC BY 4.0.
- **US agencies** (USAspending.gov, FEC, FINRA, NHTSA, CPSC, CFPB, Federal Register, USPTO, CFTC): not affiliated. Official public data of the US government. Source named.
- **openFDA** (U.S. Food and Drug Administration): not affiliated. Official API, CC0 1.0. Not intended for medical decisions.
- **ClinicalTrials.gov** (U.S. National Library of Medicine): not affiliated. Official public data, source named.
- **Central banks and statistics** (Federal Reserve, Bank of England, Deutsche Bundesbank, BIS, US Treasury, IMF, United Nations, CIA World Factbook): not affiliated. Official public data, source named, own terms apply.
- **FRED** (Federal Reserve Bank of St. Louis): not affiliated. Data for personal non-commercial use. Each series is cited with its owner and kept in memory only. Series of third parties follow the terms of their owners.
- **World Bank, EIA, SMARD** (World Bank, U.S. Energy Information Administration, Bundesnetzagentur): not affiliated. Official open data. The World Bank data is CC BY 4.0, SMARD is CC BY 4.0 with the source line "Bundesnetzagentur | SMARD.de", the EIA data is public domain. They do not endorse this program.
- **GLEIF** (Global Legal Entity Identifier Foundation): not affiliated. Open data under CC0.
- **filings.xbrl.org** (XBRL International): not affiliated. European annual reports in the ESEF format, found through the LEI. Its About page states that there are no restrictions on the use of the data. Used only to fill empty revenue, profit, equity and debt fields of European companies.
- **Wikipedia, Wikidata, Wikimedia Commons** (Wikimedia Foundation): not affiliated, trademarks of the Wikimedia Foundation. Official APIs. Wikipedia text is CC BY-SA 4.0, Wikidata is CC0, images carry their own licences, author and licence shown in the app.
- **Globe and country data** (Natural Earth, UCDP, OpenSanctions, UN Comtrade, GDACS, PortWatch, GDELT, NOAA): not affiliated. Open data or public interfaces, licence per dataset in [NOTICE](NOTICE). Natural Earth is public domain, UCDP is CC BY 4.0, OpenSanctions is CC BY-NC 4.0.
- **Aswath Damodaran, Robert Shiller, Kenneth R. French, Global Factor Data** (research data): not affiliated. Data of the authors, credited. Damodaran is free to use with attribution, the Global Factor Data is CC BY-NC 4.0, the French data carries the copyright of Eugene F. Fama and Kenneth R. French.
- **Hugging Face** (Hugging Face, Inc.): not affiliated, trademarks of Hugging Face, Inc. Hosts public datasets the app loads. Each dataset keeps its own licence.

**Prediction markets**
- **Polymarket** (Polymarket): not affiliated, trademarks of Polymarket. Public data for display, bets use practice money. Its terms restrict scraping tools.
- **Kalshi** (Kalshi): not affiliated, trademarks of Kalshi. Public data for display, bets use practice money. Its developer terms restrict the use of the API.
- **Manifold** (Manifold Markets, play money) and **Metaculus** (own token): not affiliated, shown for display only.

**Sentiment**
- **CNN Fear & Greed Index** (CNN): not affiliated, trademarks of CNN. Unofficial web endpoint. Its terms allow only non-commercial personal use and prohibit automated data gathering. Off until you confirm.
- **AAII Sentiment Survey** (American Association of Individual Investors): not affiliated. Unofficial web endpoint. Off until you confirm.
- **alternative.me** (alternative.me): not affiliated. Public API for the crypto Fear & Greed Index. Attribution required next to the data.
- **Reddit** (Reddit, Inc.): not affiliated, trademarks of Reddit, Inc. Official API with your own access. The Reddit Data API Terms apply.
- **ApeWisdom, Tradestie** (mentions on Reddit and 4chan /biz/): not affiliated. Public APIs, source named and linked. 4chan rules ask for the source and a link.
- **Hacker News, Mastodon, Bluesky**: not affiliated. Counts only, no posts. Bluesky needs your own app password.

**Crypto**
- **Kraken** (Kraken): not affiliated, trademarks of Kraken. Public market data API and public futures interface for funding rates. Its terms restrict third-party applications that use its content without written consent. Off until you confirm.
- **Binance** (Binance): not affiliated, trademarks of Binance. Public market data endpoint without a key.
- **CoinGecko** (CoinGecko): not affiliated, trademarks of CoinGecko. Official API. "Powered by CoinGecko" is named as the source.
- **Deribit, DefiLlama**: not affiliated. Public interfaces for funding rates, open interest, stablecoin supply and total value locked. Fetched on your device, source named, nothing stored.

**Logos**
- **Company logos**: trademarks of the companies, shown only to identify a stock. Taken from the Wikidata logo on Wikimedia Commons with its licence, otherwise initials.
- **Financial Modeling Prep logos** (Financial Modeling Prep): not affiliated, trademarks of Financial Modeling Prep. Unofficial image endpoint. Its terms allow personal non-commercial use only and prohibit redistribution. Off until you confirm.

**Optional with your own key**
- **Finnhub, Alpha Vantage, EODHD, Tiingo, Twelve Data, Massive (formerly Polygon.io)**: not affiliated, trademarks of their owners. Official APIs. You use them with your own key under your own agreement with each service, and each service has its own terms.
- **DeepL, CourtListener, USPTO, The Guardian, ENTSO-E, GIE AGSI+**: not affiliated, trademarks of their owners. Official APIs with your own key or token. Their own terms apply. CourtListener judge disclosures fall under 5 U.S.C. § 13107.
- **Explain assistant** (Anthropic or any OpenAI-compatible provider): not affiliated. You set up the provider yourself. The figures of the open page go to it, without your portfolio, and its terms apply.
</details>

## Privacy
- No accounts, no analytics, no advertising. Portfolio and settings stay on the device.
- Requests go directly from the device to the services under Data sources, which see the IP address.
- Congress and administration disclosures are bundled with the app. Only name, role and transactions are shown. Purpose: following publicly reported transactions. Legal basis: Art. 6(1)(f) GDPR.
- Fetched reports stay on the device until you clear the app data or uninstall the app.
- The controller is regard2462 (GitHub). For access, correction, objection or erasure, open an issue in this repository.

## Reporting a bug
Open an issue in this repository and attach the error report from the bottom of Profile › About. It is created on the device and never sent automatically. It contains no portfolio, amounts, names or keys. Read it before you attach it.

## Licence
AGPL-3.0-or-later, see [LICENSE](LICENSE). The bundled photos, the screenshots in `docs/bilder` and the data loaded at runtime keep their own licences. Authors, licences and sources are in [NOTICE](NOTICE), library licences in [THIRD_PARTY_LICENSES.txt](THIRD_PARTY_LICENSES.txt).

---

<p align="center"><a href="https://buymeacoffee.com/regard2462"><img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" height="40" alt="Buy me a coffee"></a></p>
