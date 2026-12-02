<a id="top"></a>
<p align="center"><img src="docs/bilder/titel.webp" width="100%" alt="Three phones showing the portfolio, copytrading and the globe"></p>

<h1 align="center">Tryfolio</h1>

<p align="center">A practice portfolio with real market prices for Android, iPhone, iPad, Windows, macOS and Linux. Trade with virtual money, follow Congress and well-known investors, and learn how investing works.</p>

<p align="center"><a href="../../releases/latest"><b>Download the latest version</b></a></p>

| Device | File in the [latest release](../../releases/latest) |
|---|---|
| Android 8.0 or later | `tryfolio-<version>.apk` |
| Windows 10 and 11 | `Tryfolio-<version>-windows-x64.msi` or without installation `…-windows-x64-portabel.zip` |
| Mac with Apple silicon | `Tryfolio-<version>-mac-arm64.zip` |
| Mac with Intel processor | `Tryfolio-<version>-mac-x64.zip` |
| iPhone, iPad (iOS 15 or later) | `Tryfolio-<version>-ios-unsigned.ipa`, install with SideStore, AltStore or Sideloadly |
| Debian, Ubuntu | `tryfolio_<version>_amd64.deb` |
| other Linux systems | `tryfolio-<version>-linux-x64.tar.gz` |

Free and open source (FOSS, AGPL), no sign-up, no ads, no tracking. All data stays on your device.

## Highlights

- Virtual money at live prices for stocks, ETFs and crypto, with orders, savings plans and dividends.
- Copytrading of members of Congress, the US administration and 44 well-known investors, plus insider trades.
- A 3D globe with a score for every country, stock markets of 96 countries and a sheet per country.
- The big picture: the state of the world, what a company depends on, and what an event means for your holdings.
- Markets with heatmap, sentiment, outlook and prediction markets from Polymarket and Kalshi.
- Security pages with financials, valuation and political background.
- 20 learning topics with 206 lessons, offline.
- Data that keeps itself current, with a page showing the age and source of everything the app uses.

## Practice with real prices

<p align="center">
<img src="docs/bilder/app/depot.webp" width="250" alt="Start page with the portfolio chart and positions">
<img src="docs/bilder/app/kaufen.webp" width="250" alt="Buy order screen with the number pad">
</p>

- Search with a list of recently searched securities and separate lists for stocks, ETFs, indices, commodities, currencies, bonds and crypto. Similar names are suggested for typos, an exact ticker comes first, and bonds are found by issuer and maturity.
- Crypto lists by market cap, gainers and losers of the day or week, volume, distance to the 52-week high and category.
- Several named watchlists, swipe between them; the sheet always opens full height.
- Calls, puts and knock-outs can be added to a watchlist with price and performance. They are listed apart from the securities and are left out of the portfolio analysis. Their ISIN is artificial (starts with ZZTRY, valid check digit) and can be searched for once the app knows the product.
- Market, limit, stop and trailing stop orders, a stop sale with a linked target, and the trailing distance from the average daily range.
- Savings plans and a monthly deposit of virtual money.
- One bell per security with switches for price alerts, daily move, 50-day average, volume, 52-week high or low, important headlines, insider buys and sales, analyst changes, results dates, ex-dividend dates, 8-K warning signs and the buy and sell signals of a strategy-test rule, and a note per security.
- Dividends booked after tax on the payment date; interest, withholding tax and stock splits booked automatically.
- Tax of your country of residence on sales, dividends and interest: 34 countries with rate, allowance, holding period, loss offsetting and the source of every value, German rules in full, and your own rate where the rate depends on income.
- Knock-outs, factor certificates and warrants.
- Government bonds (Germany, USA, euro area AAA basket, United Kingdom, Canada, Japan, Norway) issued by the app, priced daily from the yield curves of the Bundesbank, the US Treasury, the ECB, the Bank of England, the Bank of Canada, the Japanese Ministry of Finance and Norges Bank, with coupons credited on the payment date and repayment at maturity. 25 more countries (euro area, Czechia, Denmark, Hungary, Poland, Sweden) offer the 10-year issue valued with the ECB monthly yield, marked as monthly value. Under Markets in the search, the 10-year issue of Germany, the USA and the euro area is listed with its yield, the whole list behind it.
- Currencies against the euro as spot holdings, shown as their own class in the portfolio and in analytics.
- Display currency for all amounts in the app, converted at the current rate; a tap on an amount switches between the two currencies.
- An investment thesis per purchase and your own portfolio rules.
- Own risk rules as warnings in the order form: loss per trade and per day, trades per day, reward to risk; position size from the tightest of several limits.
- Import of your real transactions from a broker export.
- Own price files (Stooq text files or ZIP, Yahoo and other CSV) as fallback when the price sources return nothing and to fill gaps in old prices.
- Oil and gas prices fall back to the EIA spot prices (daily value with date, about a week behind), metals and farm commodities to the monthly averages of the World Bank Pink Sheet (monthly chart only). The daily closes of the stocks in the portfolio and the watchlist are recorded on the device, so a chart survives a source outage; the recording is listed under Storage and cleared on its own.
- Import of your own files, entirely on the device and without an account. UCITS ETF holdings (iShares, Vanguard, Xtrackers CSV) feed the "In which ETFs" card. Corporate bonds (CSV with ISIN, coupon, maturity, price, rating) get a yield to maturity and join the bond list. Earnings call transcripts (TXT, Markdown, PDF, or the Parquet file of the defeatbeta dataset) appear next to the SEC transcript and can go to the explain assistant. Fundamentals come from FMP or EODHD with your own key, or from a JSON or CSV export. Historical option chains (CSV and Parquet from Databento, Cboe and ORATS) show up under Options. Intraday candles and ticks (TradingView, FirstRate CSV) become an own series in the chart. Columns are recognized from the header row, with a preview, a column mapping, errors per row and delete. On the desktop files can be dropped onto the window.
- Reconciliation with an Interactive Brokers Flex report (own token and query ID, preview of the differences before anything is booked).
- Long press a security to add it to the watchlist or as a widget.
- No trading without a current price: every way of placing an order waits for a price. Without a connection the app says so and recovers at once when it returns, also after a network outage.

## Security pages

<p align="center">
<img src="docs/bilder/app/aktie.webp" width="250" alt="Security page with price, chart and your position">
<img src="docs/bilder/app/finanzen.webp" width="250" alt="Financials with revenue, profit and the way from revenue to profit">
<img src="docs/bilder/app/behoerden.webp" width="250" alt="Government money of a company with contracts, grants and the largest buyers">
</p>

- Company description from Wikipedia as a short excerpt; expanding it shows the full article in place (reference sections left out) with a small Wikipedia link at the end, licence and source at the end of the page.
- Capital use for stocks with SEC filings (US GAAP and IFRS): diluted share count change, buybacks, stock compensation as share of revenue, free cash flow after it, and debt due in five years against cash and free cash flow (US GAAP only). A tap shows form, period, filing date and a link to the filing for each figure.
- Fact sheet for each scoring or valuation system (Levermann, Piotroski, Altman, Beneish, DCF, Graham and others) in its explanation sheet: who developed it and when, what it is for, how it is built as a graphic, how well it is documented in three levels with one headline figure, its limits and sources.
- Price and chart load first, the rest of the page follows. Prices in lists and on the security page show the same figures.
- Chart with your buys, sells, dividends, orders and price alerts, plus the expected 30-day price range. Charts across the app carry a time axis, the value under your finger and a legend where several series share one chart, such as shaded US recessions.
- Ten indicators with explanations and a track record per security.
- Advanced chart with candles and drawing tools (trendline, horizontal line, Fibonacci levels, Elliott wave count, note, mark), saved per security and part of the portfolio export. Optional earnings line (earnings per share times P/E 15 or the stock's own median P/E).
- Signals at a glance: insiders, Congress, rating changes and unusual options.
- Estimate revisions in the analyst sheet: direction and percent of the EPS estimate over 90 days, plus upward and downward revisions of the last 7 and 30 days.
- What moves the price: beta to the home index, to the dollar index and to oil, and the sensitivity to 10-year yields, from two years of daily returns with R2 as strength.
- Index membership in the history timeline: dated additions to and removals from the S&P 500 and Nasdaq-100 (shipped member lists) and DAX, MDAX, SDAX, TecDAX, Euro Stoxx 50, Dow Jones, FTSE 100 and other indices (Wikidata, where dated). Memberships without a date are left out.
- An "Assessments at a glance" block at the top of a stock page with one row per source (valuation models, analysts, Levermann, insiders, net score) in one colour scale, and a note when they disagree.
- Factor grades from A+ to F against the industry (valuation, growth, profitability, momentum, changes in earnings estimates) and, for dividend payers, dividend grades (safety, growth, yield, consistency), in a sheet under "Valuation and key figures". The industry needs at least 10 stocks with the figures, otherwise the sector or the market is used. A tap on a grade shows the figures behind it.
- Valuation and key figures with traffic lights, including the P/E on average earnings, valuation against the stock's own history (weekly line, reported or rolling, unusual reporting dates can be hidden, US industry P/E as second line), a fair value to calculate yourself with sliders for earnings growth and the P/E at the end, and balance sheet scores (Piotroski, Altman, Beneish).
- Expected P/E: where Yahoo gives none, the app estimates it from analyst and earnings figures, labelled as an estimate, with the calculation behind a tap on the row.
- The comparison of key figures marks US GAAP and IFRS filers when both appear, because IFRS lease accounting lifts EBITDA and operating cash flow.
- Valuation by models: DCF, Graham number and formula, earnings power value, Gordon, residual income, Lynch, multiples against the stock's own history and the industry, and net-net as a floor. The median of the models is the price target. The margin of safety against it gives Undervalued, Fairly valued or Overvalued by fixed rules, and the balance of pros and cons on the same page shifts both thresholds by up to 10 percentage points. Every step of the calculation and the limits of the method can be opened. Not investment advice.
- Profit by segment next to the revenue share (operating profit, margin, share of group profit, with the unallocated remainder as its own row), earnings quality (cash conversion and accruals ratio over up to five years) with the balance scores, and payout coverage (dividends and buybacks against free cash flow, fixed thresholds) in the dividend block. Segment profit comes from the annual report and appears only where the company reports it. Not investment advice.
- Number of employees over the years.
- Financials: income statement, balance sheet, cash flow, earnings per share and dividend, with CSV export.
- Stock export from the header of a stock page: a one-page summary (image or PDF) with chart, balance scale, balance quality, valuation, analysts, dividend, country risk and group, or a multi-page PDF report with business, balance sheet, valuation, scenarios, market environment, country risk, group chart, insiders, news and sources. Chapters without data are left out. Every page carries the note that it is not investment advice. The image opens in a preview first (zoom with two fingers). After the download a Share button appears (on desktop: Show in folder). The advanced chart (with indicators and drawings, naming its price source), the portfolio history (amounts can be hidden), the heatmap of markets, ETFs and indices, the network and the org charts export images the same way.
- The export opens with an "At a glance" box: the rating of the valuation models, what speaks for and against with the figures behind it, and the note that it is not investment advice.
- Earnings: the move priced in by options, the usual move and the actual one, plus the press release of the quarter and a bell on the results date. Events link to the investor relations page, the company website and the announcements. When the quote source names no investor relations page, the website from Wikidata fills in. The quarter sheet of US stocks searches the SEC filings of the last 5 years for a keyword.
- No rating, price target or verdict where the key figures it needs are missing.
- Analysts with the range of price targets, a bull and bear case, and the hit rate of each analyst house.
- Options: expected move per expiry, unusual contracts, premiums for selling options with the chance that they expire worthless, call and put walls, gamma exposure, volatility with IV rank, and a calculator for strategies with payoff, break-even and the sensitivities delta, gamma, theta and vega, each explained on tap. Pick an outlook, any listed expiry or your own date, and buy the strategy as warrants and shares. Every strategy goes into the portfolio in one go, sold options included, covered by shares or cash that stay bound until you buy them back or they expire. Premium traded by estimated side: bought calls against bought puts, sold contracts listed apart without a direction.
- Short selling: short interest history, fails to deliver and the Reg SHO threshold list.
- Background for US stocks: lobbying, Congress trades, campaign contributions, layoff notices, FDA approvals and recalls, a link to the CFPB complaint database for banks and financial firms, clinical trials by phase for pharma and medtech, vehicle recalls and open investigations for carmakers, product recalls for consumer goods makers, large institutional holders with a count of all 13F funds that bought or sold.
- Company block on a stock page: one collapsed section that lists the topics with data (locations, history, backlog, auditor, litigation, layoffs, patents, emissions, government money) and shows them one below the other when opened.
- Company facts: layoff notices per quarter (WARN Act), US patents per year with technology fields and patents per R&D dollar (with your USPTO key), direct emissions of reporting facilities in the US (EPA) and the EU (Emissions Trading System, Union Registry), matched to listed parents including subsidiaries.
- Government money: what a company gets from the state in the last 12 months as contractor and as recipient of grants, payments and loans, with the change on the year before, the share of revenue, a yearly chart and the largest buyers and programs (USAspending, TED, Contracts Finder, EU budget).
- Warning signs and takeovers of US stocks from 8-K filings of the last 24 months: auditor change, restatement, delisting notice, CEO or CFO departure, bankruptcy, impairment, with insider sales in the 60 days before, and deals with the price reaction.
- Connections card on stock pages and a full-screen network: suppliers, customers, stakes, financing, competitors, board seats and government funding between companies, expandable node by node, with cycles such as stake and purchase in both directions highlighted, a statement block that reads the network, a source link on every connection, and an SVG export of the whole network with labels and logos. A curated bundle covers the AI deal network; filings, GLEIF and Wikidata add connections per company. Major customers named in annual reports (SEC XBRL, shipped file) show up the other way round as suppliers of the named company, with revenue share, year and a link to the filing.
- Ownership and rights under “Background”: org chart from holders to share classes with capital and votes side by side, votes per share, what your class lets you decide, annual meeting results from 8-K filings and activist investors from Schedule 13D, with sources.
- Group and leadership under “Background”: org chart with parent company, shareholder meeting, supervisory and management board or board and executive officers by seat, people with their roles, segments with revenue share and subsidiaries by country (GLEIF, SEC Exhibit 21, Wikidata), listed subsidiaries open their security page.
- All four org charts (ownership and rights, group and leadership, political system, authorities) also open as a full-screen chart: boxes and right-angled paths from top to bottom, arrows for who appoints, leads or owns, dashed for elections and oversight, percentages on the paths, countries and long lists grouped and expandable, zoom and pan, tap a box like in the list, SVG export.
- In ownership and rights every owner expands to the layer below (owners, other holdings, subsidiaries, from Wikidata, loaded when you expand it). The same holder under different spellings is merged, weak Wikidata values such as old headcounts are left out, and each owner sheet shows a Wikipedia summary with a link.
- Locations of a company: subsidiaries per country (SEC Exhibit 21, GLEIF, Wikidata), countries named in the annual report, share in high-risk countries and EU-listed tax jurisdictions, and a globe with the countries highlighted.
- History as a timeline: founding, IPO, acquisitions, renames, ticker and headquarters changes, splits, CEO changes and bankruptcy, with the price reaction on exact dates.
- Backlog of US stocks from SEC XBRL data: remaining performance obligations over the last quarters with change on the year and as a multiple of annual revenue.
- Auditor of US stocks: firm and tenure from the annual report, engagement partner and other auditors from PCAOB Form AP, going concern doubt, material weakness in Item 9A and critical audit matters.
- Litigation and penalties of US stocks: cases from the annual report, accrual from XBRL, SEC litigation releases and proceedings, and EPA environmental penalties of the last five years, plus OSHA workplace safety penalties of the last five years (with your free Department of Labor key).
- Lawsuits and judgments of any listed company: open federal cases and judgments (plaintiff or defendant, with your free CourtListener token), EU Court of Justice and General Court judgments, UK CMA cases and US Department of Justice settlements, with yearly charts of new cases and penalties.
- UK stocks: major holdings notifications (TR-1).
- ETFs: largest holdings and your look-through exposure. For US index ETFs, the gap to the index per fiscal year as the fund reported it to the SEC. Per stock, the ETFs that hold it among their ten largest positions.
- Commodities with an explanation of what moves the price, a balance of measured drivers for and against (real yield, dollar, positioning, inventories, futures curve, season, El Niño), price signals, the futures curve and options on the matching ETF. Oil with world production, consumption and inventories by country. Oil and natural gas by country: production, consumption, net exports and imports (EIA) and gas flaring estimated from satellite images (Colorado School of Mines). Monthly crude oil and natural gas stocks and production by country from JODI. Gold with central bank reserves by country and the largest buyers and sellers of the last 12 months (IMF).
- Review and comparison: what an amount or savings plan would have become, compared with your portfolio, stocks, ETFs, indices, strategies, investors and politicians.
- Savings plan lookback: lump sum against instalments over every start month, and buying dips against steady saving.
- Strategy test with costs and dividends, signal rules and the 16-week rhythm, exits by stop, trailing stop, time or profit target, figures per trade, the same rule on your other securities, a parameter landscape, a comparison against randomly shifted trades, resampled price paths, rolling start dates, a savings-plan variant, a walk-forward run, a target volatility rule that sizes the position by recent volatility, the probability of backtest overfitting, the minimum track record length and a test of the best of many variants against buy and hold; the signal can come from another security and a fallback security can replace cash.
- Intraday review on 5-minute candles: opening range breakout over the last weeks and a replay of the rest of the trading day with stop and target.
- Momentum rotation across 2 to 10 securities with monthly ranking, tested against buy and hold and a benchmark index.

## Copytrading

<p align="center">
<img src="docs/bilder/app/copytrading.webp" width="250" alt="Copytrading list with the latest trades of members of Congress">
<img src="docs/bilder/app/rangliste.webp" width="250" alt="Leaderboard of Congress members against the S&P 500">
</p>

- Leaderboard: who beat the S&P 500 over the last twelve months.
- Politicians: trade day and filing day side by side, with the delay between them. A replica starts at the close after the filing, as you could have copied it.
- 44 well-known investors with their 13F holdings up to the latest quarter.
- Congress buys: a strategy from all reported purchases, with a backtest.
- UK House of Commons: registered shareholdings of MPs with search by person or company; a stock's page lists MPs with a registered holding in that company.
- Administration: cabinet, Fed governors and officials with their trades.
- Presidential documents: executive orders, proclamations and memoranda of the last twelve months, matched to a stock when the title names a company or its product.
- Insiders: US Form 4 filings with filters, cluster buys and a management-only view, trends for many other countries.
- Executive pay: CEO pay and pay actually received from the proxy statement against the share return, last five years.
- Rare insider buys, an “Overlaps” list of stocks that insiders, Congress and funds buy at once, and an insider simulator under “Track record” with adjustable rules for cluster buys (several executives of a company buy their own shares within days).
- Congress by sector: buys and sells by sector over 90 days, with the delay between trade and filing.
- Party, committees, assets, debts and the original PDFs per person.
- Copy a person or strategy with an amount or as savings plans, with a bell for new filings.
- All 13F funds of a quarter: the most bought and most sold stocks, plus a search for any other fund.
- Compare portfolios in one chart.
- Data bundled with the app is refreshed before every release build (`tools/aktualisieren.py`), so a new app version brings new data. The app fetches newer filings itself where the sources allow it, and Profile > Advanced > Data status shows the date per group.
- Ranking of the model portfolios by return, volatility, drawdown and return per risk (Sharpe ratio) per period.
- Overview per group: largest holdings by total value, most traded stocks, and stocks below the entry price of members of Congress, the administration and investors. A stock's page lists the insiders who bought on the market and now sit below their entry price, with sales taken into account.

## Markets

<p align="center">
<img src="docs/bilder/app/heatmap.webp" width="250" alt="Markets heatmap of the largest stocks">
<img src="docs/bilder/app/stimmung.webp" width="250" alt="Sentiment gauges for stocks, retail investors and crypto">
<img src="docs/bilder/app/ausblick.webp" width="250" alt="Markets outlook with the expected Fed rate path">
</p>

- Heatmap of the 500 largest companies, your portfolio or an index, from one day to one year.
- What moves the index: the stocks that add or take the most, in index points.
- Theme baskets such as AI or defence with their breadth; sectors with P/E and dividend yield.
- Movers with relative volume, IPOs, earnings, ex-dividend dates and stock splits with calendars; an IPO overview with the largest offerings. Each IPO sheet compares the first trading day with other recent IPOs, shows how other IPOs stood against their issue price after one month, six months and one year, and lists shareholders, banks and the lock-up period from the SEC prospectus. A Lock-ups tab lists recent IPOs whose lock-up ends within 90 days.
- Sentiment: overall gauge, Fear & Greed, retail mood, put/call ratio, early warning signs with a look-back on how they stood before past crashes, price against trading volume, and futures positioning.
- Outlook: an overall verdict with a balance of all signals, a phase counter of seven market factors, then interest rates with the Fed's own rate projections (dot plot) next to the market's expected path, recession, inflation and oil with Polymarket bets, plus an economic calendar and patterns of the past, including the winter half-year against the summer half-year compared with staying invested.
- What the numbers mean: each economic release with its surprise and the usual chain to rates, currency and sectors, checked against the day's market reaction.
- Yield curves, VIX curve, sector rotation and most discussed stocks on Reddit.
- Breakthroughs per topic with strict filtering, expected milestones, work in progress, a look back and fields that speed themselves up, with matching ETFs.
- Inventories and economic data, with a bubble detector; each bubble sign opens a card with its thresholds on a scale, past peaks such as 1929, 2000 and 2021, and its history where the source provides one. Bottom signs cover the opposite case. Both look back: how the bottom signs stood at each major S&P 500 low since 1932, false alarms included, and which bubble signs were on red at each high before a decline since 1929. A monthly four-factor rule (rates, inflation, dollar, season) says invested or not invested.

## The world on a globe

<p align="center">
<img src="docs/bilder/app/globus.webp" width="250" alt="3D globe coloured by the overall score of each country">
<img src="docs/bilder/app/boersen.webp" width="250" alt="Globe coloured by the daily change of each country's stock market">
<img src="docs/bilder/app/land.webp" width="250" alt="Country sheet with the overall score and key figures">
</p>

- Overall score from 0 to 100 for every country from prosperity, growth, stability, governance and security, with a ranking of all states.
- Stock markets of 96 countries in one view, plus growth, inflation, unemployment, debt, business cycle and trading hours.
- Time slider back to 2000 and forward along the IMF forecast, country names as you zoom in.
- Country sheet: the five parts of the score, charts for the economy, sectors and companies, largest listed and unlisted companies, structural problems and the programs against them, debt sustainability, policy rate history with the latest moves, risks, ratings, elections, sanctions and trade, price level and purchasing power against your own country, currency strength, the Big Mac index, rankings such as the Human Development Index and the Global Innovation Index, the country risk premium for equities and the FATF lists of countries under increased monitoring or a call for action.
- More World Bank figures in the country sheet, each with its year and a tap for the explanation: stock market value, stock turnover, equity inflows, trade openness, savings and investment rate, bad bank loans, bank capital, private credit, external debt and its service.
- Two org charts per country: political system (form of state, head of state and government, parliament with seat distribution and governing parties, supreme court, next election) and the authorities investors care about (central bank with policy rate, supervisors, stock exchanges, tax and statistics offices) with links, from the public member lists of BIS, NGFS, IOSCO, ISO 10383, UN Statistics Division, IOTA and CIAT.
- Exchange and independence per country: market class, exchange system (hours, settlement, regulator, short selling, access for foreigners) and scales for rule of law, corruption, liberal democracy, press freedom and central bank independence (V-Dem, Romelli CBIE).
- Governing parties per country with their position on economic questions (Chapel Hill Expert Survey, Global Party Survey, ParlGov), the governing parties marked in the seat chart.
- Cards for global institutions (UN, WHO, IMF, World Bank, WTO, BIS, OECD, G7, G20, FSB, ECB, Fed, OPEC, NATO, EU and more) with members you can highlight on the globe.
- Your portfolio on the globe by country of operation, with or without ETFs, and a summary of how spread out it is.
- Chokepoints such as Hormuz, Bab el-Mandeb, Suez, Panama and the Taiwan Strait, El Niño and rising tensions.
- Conflicts since 1946 and geopolitical risk since 1900 per country sheet, with war years and the longest run without a break.

## The big picture

<p align="center">
<img src="docs/bilder/app/lage.webp" width="250" alt="State of the world in six topics with the figures behind them">
<img src="docs/bilder/app/abhaengigkeiten.webp" width="250" alt="What a company lives on: revenue by segment and region">
<img src="docs/bilder/app/waswaere.webp" width="250" alt="What-if calculations for the portfolio">
</p>

- State of the world in six topics: economy and inflation, interest rates, geopolitics, commodities and energy, climate, technology.
- Political uncertainty: geopolitical risk since 1900, economic policy uncertainty and stock market news, each ranked against all months of its series.
- Outlook: implied equity risk premium since 1961 next to the 10-year US yield.
- Per stock, what it lives on: revenue by segment, region and major customer from the annual report, for companies that file with the SEC.
- Per stock, what it depends on: country and parent company, raw materials of its industry and who mines them, chokepoints, tensions and policy programs.
- Per stock: P/E against the US industry with the industry history since 2015 and the list of the industry's companies, and the tone of news coverage against the two months before.
- How the price has moved with oil, interest rates, the dollar, copper, gold and the chip cycle, shown only where the link holds up.
- What does this mean for me: from an event such as a blocked strait to the holdings it touches.
- What if: oil, copper and gold moves as a range for your portfolio, and events such as a Taiwan blockade with the holdings affected.
- Look-back: how the warning signs stood before every crash since 1927, with hits and false alarms.

## Stock finder

<p align="center">
<img src="docs/bilder/app/aktienfinder.webp" width="250" alt="Stock finder list with points for each stock">
</p>

- Scores from 0 to 100 for valuation, quality, market power, analysts, price trend, insiders, short selling and Reddit, with adjustable weights.
- Best stocks per industry and a suggested portfolio of single stocks, spread across industries, sectors and countries.
- Markets from all stocks to single regions and 20 indices.
- Holdings of any ETF as the stock pool: sort and filter its stocks by score and the other criteria, with the weight in the ETF per stock. A row under the heatmap on the ETF page opens it.
- Filters for industry, region, country, size, dividend and score.
- Sort by the balance of pros and cons, Piotroski, Altman, Beneish, Levermann and the other ratings. Warning signs such as a high Beneish M-Score or a low Altman Z-Score lower the points and show a warning line, and a filter hides these stocks.
- Check a single stock: search any share and see its points and ratings as on its own page.
- 42 templates, among them screens of well-known investors and setups such as a pullback in an uptrend, results as CSV.
- Scan for price patterns on daily closes: new 20-day high, bull flag, back above the 20-day average, RSI oversold and RSI reversal.
- Backtest of the scoring against the index members of the time, compared with 1,000 random portfolios from the same index; the finder is shown after costs and marked as not statistically confirmed.
- Radar for early signs such as Reddit mentions, insider group purchases and unusual volume.

## Portfolio analytics

<p align="center">
<img src="docs/bilder/app/analytics.webp" width="250" alt="Portfolio tools in analytics">
</p>

- Portfolio profile above the holdings: a six-axis web of 36 checks (valuation, growth, past performance, financial health, dividend income, diversification) weighted by portfolio share, each axis opening to its checks and the holdings pulling it down, plus gauges for spread, risk and expected dividends.
- Returns (time-weighted and IRR) for the portfolio and each security, drawdown, volatility, return per risk (Sharpe ratio), Sortino ratio and capital account, with a table of the largest drawdowns, up and down capture, Omega and gain to pain.
- Tools in ten rows: related tools share a row and open as pages with a tab bar to swipe through (portfolio check, returns and dividends, weighting, saving and withdrawing, strategies, long-term markets, analysts, options).
- Portfolio check with traffic lights, the limit behind every rule, the country spread as an effective number of countries and risk contribution per holding.
- Evaluations of your history: largest decline with start, low and recovery, best and worst month and trade, costs over the years, and the portfolio with and without reinvested dividends.
- Return and risk of every holding in one chart, underwater chart, distribution of returns, rolling figures and a currency shock.
- Investor profile and self-check.
- Portfolio history after inflation, compared with eight indices, with closed sales by holding period and trigger. The key figures comparison of two to five stocks adds the largest decline and the rolling 10-year return since listing, nominal or real (US or euro consumer prices from FRED and the ECB).
- Monthly grid of returns: years as rows, months as columns, coloured by monthly return with the yearly return on the right, for the portfolio and for every stock or index.
- Crash test, also for a test portfolio, Monte Carlo simulations (assumed rates or monthly returns drawn from the own holdings' history) and dividend calendar.
- Factor breakdown: loadings of the portfolio on market, size, value, quality and momentum with their uncertainty, overall and rolling, and the unexplained return per year.
- Rebalancing with your own categories and target weights set by tapping a row, and a list of whole shares to buy and sell with the remaining cash.
- Selling options (where the premium is highest), unusual contracts, the options calculator and new analyst ratings for your holdings and watchlist, and a ranking of analyst houses by hit rate.
- Withdrawal plan: target wealth and years to reach it, withdrawal rules tested on every start year since the 1870s, with the tax of your country as an option.
- Beating the market: studies on funds, stock returns and day trading as charts, each figure with its source, and published return patterns in their study sample against the years after publication.
- Leverage simulator: what daily reset leverage would have made of any price series, with financing, costs and path loss, short as negative leverage, and the same leverage through the big crises.
- Efficient frontier of your holdings with lowest volatility, highest return per risk (Sharpe ratio) and equal weighting, as a look back.
- Portfolio backtest: up to three mixes of securities with rebalancing rules, costs and a savings rate against an index, with the return by holding period.
- Market history: up to three mixes (such as 60/40, the Permanent Portfolio, All Weather or the Golden Butterfly) of stocks, bonds, money market and gold side by side, in real terms since 1871, with the deepest decline and the spread of returns by holding period.
- Market sayings and rules of thumb: 64 old rules (sell in May, buy the dip, golden cross, don't fight the Fed, the 4 % rule, the rule of 72 and more) checked against S&P 500 prices since 1928, rates, valuation and factor data, each with a verdict, the figures and a small chart. Rules that open data cannot test say what is missing.
- Exchange rates since 1971 in the market history: the US dollar in euro (D-mark before 1999), pound, yen, franc and Canadian dollar, with high, low and change.
- My trading days: a calendar with a daily review for every past day, also for imported portfolios.

## Prediction markets

<p align="center">
<img src="docs/bilder/app/grosse_wetten.webp" width="250" alt="Biggest bets on Polymarket in the last 24 hours">
</p>

- Bets with practice money on Polymarket and Kalshi, sold early at any time.
- Biggest bets by topic and notable bets of successful traders.
- Manifold (play money) and Metaculus (community forecast, own token required) as further sources, shown separately and marked as such.
- Your public Polymarket address shows your real positions, read only.
- Notice for Germany: bets in the app use practice money only. Real-money bets on Polymarket and Kalshi cannot be licensed in Germany, and taking part from Germany is not permitted (German Joint Gambling Authority, GGL).

## News and learning

<p align="center">
<img src="docs/bilder/app/news.webp" width="250" alt="News feed by provider">
<img src="docs/bilder/app/rueckblick.webp" width="250" alt="Daily review with market and portfolio moves">
<img src="docs/bilder/app/wissen.webp" width="250" alt="Learning section with topics">
</p>

- Headlines from financial news, central banks and authorities, per market and per stock, in English optionally from English sources only.
- Headlines by industry or theme (oil, banks, semiconductors, solar, crypto, gold, pharma and more): the industry pill collects every headline about it, and each theme in Markets > Trends has a News row that opens the list.
- Original article in the in-app browser on Android. The reader view ("Show text only") extracts the text on your device when you tap it on Android; on desktop, non-allowlisted publisher articles open in your system browser. Only authorities and central banks are read automatically. Nothing of the article text is stored or passed on, only headline, link and a short excerpt are kept. Some sources show headline, source, time and the link to the browser only, without excerpt.
- About 130 more feeds (news agencies, newspapers, broadcasters, portals, crypto, press releases, central banks, authorities, tech, blogs), all off until you switch them on in the sources sheet. Each shows headline, short excerpt and link; the article opens on the original page first and the text is read only on a tap.
- Your own RSS and Atom feeds as extra categories (addresses are checked when added, can be renamed and removed, show headline, short excerpt and link only, and travel with the backup file), search and bookmarks.
- arXiv categories (optics, mesoscale physics, signal processing) as optional feeds, headline and link to the abstract page only, off until you switch them on.
- Daily review at a time you choose, weekly review on Fridays.
- Notifications by type, each with its own switch, and all bells (securities and copytrading people) in one list.
- 20 learning topics with 206 lessons, charts and calculators, offline, in German and English. Lessons on key figures show an example with today's values. Terms in the lessons link to the glossary, and the calculators work in your display currency.
- Track record: insider clusters, sold puts, Congress trades, IPOs and the 16-week rhythm checked against the data.

## Widgets and desktop

<p align="center">
<img src="docs/bilder/app/widgets.webp" width="250" alt="Widgets for sectors, Congress by sector, signals of a stock and selling options">
</p>

- 47 Android home screen widgets in your display currency and language, including sentiment, globe with tappable countries, heatmap, bubble risk, outlook, sectors, Congress by sector, overlaps, portfolio with chart, selling options, warning signs, lessons, stock finder, watchlist, markets, movers and orders.
- Long press a tile on the start page, a tab or a heading in the app to add a matching widget, set to what you are looking at.
- Desktop version for Windows, macOS and Linux with the same features.
- Appearance: system, light, dark or sepia; logos in color or black and white, round or square; dividers on or off. Logos come from the first source whose image is sharp enough for the tile, otherwise the next source or a letter tile. Every sheet closes with a short, calm pull down.
- A portfolio moves between phone and computer as a file.

## Made with AI

This app was made with AI. The code, the texts and the data pipelines were written with the help of AI models, and a person directs the work, tests it and decides what goes in. Mistakes are possible. Check figures that matter to you against the original source, every connection and number links to one.

## Installation

<details>
<summary><b>Notes for Windows, Mac and Linux</b></summary>

- The packages are not signed. Windows asks via SmartScreen on first start ("More info", then "Run anyway").
- Mac (macOS 11 or later, `mac-arm64` for Apple silicon, `mac-x64` for Intel): unzip and move `Tryfolio.app` to Applications. The app is not notarised. On macOS 15 and later, open it once, dismiss the warning, then choose "Open Anyway" under System Settings, Privacy & Security. On macOS 14 and earlier, control-click the app and choose "Open". If macOS says the app is damaged, run `xattr -dr com.apple.quarantine /Applications/Tryfolio.app` in Terminal.
- Mac keys: Cmd+K search, Cmd+W close window, Cmd+, settings, Cmd+Q quit. On Windows and Linux search is Ctrl+K.
- Debian, Ubuntu, Linux Mint: `sudo apt install ./tryfolio_<version>_amd64.deb`. The entry appears under Office and the app starts with `/opt/tryfolio/bin/Tryfolio`. Other distributions: unpack the `tar.gz` and start `Tryfolio/bin/Tryfolio`. Java is bundled, nothing else to install.
- Linux display: the app runs through XWayland on Wayland. Whole-number scaling follows `GDK_SCALE`. For fractional scaling start it with `JAVA_TOOL_OPTIONS=-Dsun.java2d.uiScale=1.5`. Notifications use `notify-send` (package `libnotify-bin`).
- Window size and position are remembered. Only one copy runs per user, a second start shows a message.
- Checksums are in `SHA256-windows.txt`, `SHA256-linux.txt`, `SHA256-mac.txt` and `SHA256-mac-intel.txt`.
- Desktop data: Windows `%APPDATA%\Tryfolio`, macOS `~/Library/Application Support/Tryfolio`, Linux `~/.local/share/tryfolio`.
- A daily check for new versions can be switched off in the profile under notifications.
</details>

<details>
<summary><b>iPhone and iPad</b></summary>

- The IPA is not signed. SideStore, AltStore or Sideloadly sign it with your own Apple ID while installing it.
- Sideloadly on Windows needs iTunes and iCloud from Apple's website, not from the Microsoft Store.
- On the iPhone, trust your own profile under Settings → General → VPN & Device Management. From iOS 16 on, also turn on Developer Mode.
- With a free Apple ID the installation lasts 7 days, then refresh it or install it again. At most 3 such apps can be installed at a time.
- Not yet on iOS: app lock, widgets and notifications in the background.
</details>

<details>
<summary><b>Building</b></summary>

Requirements: JDK 17 and the Android SDK.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug   # Android (assembleRelease needs TRYFOLIO_KEYSTORE_DATEI, or -PdebugSigniert=true for a local test build)
./gradlew :desktop:run                  # start the desktop app
./gradlew :desktop:test                 # tests and a walk through the interface without a window
./gradlew :desktop:createDistributable  # program folder with its own Java runtime
./gradlew :desktop:packageMsi           # Windows installer (downloads WiX)
./gradlew :desktop:packageDeb           # Debian package, Linux only
```

On Windows use `gradlew.bat`. How the app is tested is described in [docs/QA.md](docs/QA.md) (in German).

| Directory | Contents |
|---|---|
| `app/src/main/java/…/ui` | Compose interface |
| `…/engine` | calculation logic |
| `…/market` | prices, news, prediction markets, copytrading |
| `…/data`, `…/i18n` | models, storage, German and English |
| `app/src/main/assets` | learning section, catalogue, bundled data |
| `app/src/android/java` | Android platform layer |
| `desktop` | Windows, macOS and Linux |
| `tools` | scripts for filings and signing the source list |
| `app/src/test` | tests |
</details>

<details>
<summary><b>Limitations</b></summary>

- Orders, savings plans and the monthly deposit run while the app is open. The next start makes up for limit, stop and trailing stop orders, savings plans and deposits in between from the price history.
- Prices come from an unofficial Yahoo Finance interface and may be delayed.
- Indicators only describe past prices.
- Congress filings give amounts as ranges and are reported up to 45 days late. Paper filings are read by text recognition, and unreadable rows are missing.
- Outside the US, Germany and the large European registers, amounts are read from forms, and unreadable forms are missing.
- 13F data covers listed US securities at quarter end, without short positions.
- Prediction market bets use practice money at the displayed price, without fees or market depth.
- MarketWatch articles need an embedded browser on a computer, downloaded on first use if you agree.
- Desktop notifications work only while the app is open. The Mac version is not notarised by Apple.
</details>

<details>
<summary><b>Data sources and use</b></summary>

Prices, company data, option chains, news and filings come from third parties at runtime and are not covered by this app's licence. The terms of each source apply.

- Prices, ETF holdings, annual reports, similar stocks and stock splits: Yahoo Finance.
- Calendars for IPOs, earnings, dividends, stock splits and economic data: Nasdaq. Earnings estimates in the overview per company: Nasdaq and Yahoo Finance.
- Congress and administration filings: Clerk of the US House of Representatives, Senate eFD system, U.S. Office of Government Ethics and whitehouse.gov. Under 5 U.S.C. § 13107 they must not be used for commercial purposes, for establishing anyone's credit rating or for soliciting money. The app is a free learning and practice program.
- Newer Senate filings: Congress Trading Monitor (MIT).
- UK Register of Members' Financial Interests: contains Parliamentary information licensed under the Open Parliament Licence v3.0.
- Investors: 13F data from the SEC (EDGAR, Form 13F data sets) and 13f.info, tickers from OpenFIGI.
- Insiders: SEC Form 345 data sets and EDGAR, BaFin, Finansinspektionen, Autorité des marchés financiers, Autoriteit Financiële Markten, SIX Exchange Regulation and further registers fetched on the device for personal use only; UK director dealings and major holdings notifications (TR-1) via Investegate after a one-time confirmation as a private investor; Denmark, Finland, Iceland and the Baltic states via the Nasdaq Nordic news interface; Hong Kong as a link. Lists you download yourself (for example BSE India, Consob, Bundesanzeiger, FCA short positions, Qatar) can be imported and stay on the device.
- Politics and agencies: EU Transparency Register, German Bundestag, HATVP, USAspending.gov, FEC, WARN Feed (CC BY 4.0), openFDA (CC0), ClinicalTrials.gov (U.S. National Library of Medicine), NHTSA, CPSC, CFPB, Federal Register, FINRA.
- News: tagesschau.de, Yahoo Finance, Google News, CNBC, Reuters (optional, off by default, headline and link only), MarketWatch, BBC News, n-tv, Süddeutsche Zeitung, Handelsblatt, The New York Times, derStandard.at, DER AKTIONÄR, Nasdaq, finanznachrichten.de, The Defiant, Decrypt, ECB, Federal Reserve, Bank of England, Deutsche Bundesbank, Swiss National Bank, BIS, Destatis, European Commission, BEA, BaFin, EIA, blogs and letters. English-language additions, off by default until chosen: CBC News, Channel NewsAsia, Hindustan Times, Bank of Canada, ECB blog, Federal Reserve speeches, EIA press releases, US Department of Energy; headline, short summary and link only. Bundle "AI and chips", off by default until chosen: IEEE Spectrum (AI), BBC News (technology), CNBC (technology), The Guardian (AI); headline, short summary and link only. Further feeds, off by default until chosen, from news agencies, newspapers, broadcasters, portals, crypto media, press release services, central banks, authorities, tech sites and blogs (list in `RssQuellen.kt`), plus TechCrunch, The Verge and Ars Technica (AI); headline, short summary and link only. Topic tags (earnings, takeovers, rates, regulation, chips and AI, funding, commodities, crypto) are set on the device from the headline and summary.
- Prediction markets: Polymarket and Kalshi; Manifold (play money) and, with your own token, Metaculus (community forecasts) for display only.
- Crypto background: funding rates and open interest from Kraken Futures, with Deribit as fallback; stablecoin supply and total value locked from DefiLlama. Fetched on the device for personal use, nothing is stored.
- Globe and countries: country outlines from Natural Earth (public domain), economic figures from the IMF World Economic Outlook (DataMapper), World Bank (CC BY 4.0), United Nations (CC BY 3.0 IGO) and the CIA World Factbook, conflicts from UCDP (CC BY 4.0), sanctions from OpenSanctions (CC BY-NC 4.0), trade from UN Comtrade, disasters from GDACS, chokepoints from IMF PortWatch, tensions from GDELT, El Niño from NOAA, country facts from Wikidata (CC0) and Wikipedia, political systems from the CIA World Factbook, authorities from member lists of BIS, NGFS, IOSCO, ISO 10383, UN Statistics Division, IOTA and CIAT (non-commercial use where the lists require it), electricity generation and consumption in Germany from SMARD ("Bundesnetzagentur | SMARD.de", CC BY 4.0) and, with your own token, day-ahead power prices from the ENTSO-E Transparency Platform. Index quotes from Yahoo Finance and, where Yahoo carries none, directly from the exchange.
- Dependencies: annual reports from the SEC (EDGAR), parent companies from GLEIF (CC0), raw materials from the U.S. Geological Survey (Minerals Yearbook, Mineral Commodity Summaries), World Nuclear Association and World Bank prices (CC BY 4.0), world oil production, consumption and inventories from the U.S. Energy Information Administration (Short-Term Energy Outlook, public domain), monthly crude oil and natural gas production and stocks by country from the JODI Oil and Gas World Databases (Joint Organisations Data Initiative, jodidata.org, Copyright JODI, free download without a data licence, acknowledged as requested by IEF/JODI), central bank gold reserves from the International Monetary Fund (IRFCL), company facts from Wikidata (CC0).
- Long-run country history: returns, inflation, credit and crisis years since 1870 from the Jordà-Schularick-Taylor Macrohistory Database (CC BY-NC-SA 4.0, non-commercial use, fetched on the device at run time and stored only there, see NOTICE) and real house prices and incomes since 1975 from the Federal Reserve Bank of Dallas International House Price Database (not for private gain, credited to the Bank, see NOTICE).
- Early Bitcoin prices: daily closes from July 2010 until the regular price history starts in September 2014, used in the strategy test, from Coin Metrics Community Data (CC BY-NC 4.0, non-commercial use, see NOTICE).
- Lifetime returns of US stocks since 1926 in Beating the market: distribution by class, counted from the table by Hendrik Bessembinder (Arizona State University); no single-stock figures are included.
- Very long country series: consumer prices, short-term rates and government bond yields for Sweden from 1290 from Sveriges Riksbank, Historical Monetary Statistics of Sweden, and for Norway from 1516 from Norges Bank, Historical Monetary Statistics for Norway (see NOTICE).
- Currency and purchasing power: price levels and purchasing power parity from IMF World Economic Outlook figures, exchange rates and real effective exchange rates from the World Bank (CC BY 4.0), the Big Mac index from The Economist (CC BY 4.0), the Human Development Index and related indices from the UNDP Human Development Report (CC BY 3.0 IGO), Gini, logistics and human capital indices from the World Bank (CC BY 4.0), the Global Innovation Index from WIPO (CC BY 4.0), country risk premiums from Aswath Damodaran (NYU Stern, free to use with attribution), the FATF lists (CC BY 4.0), the Corruption Perceptions Index from Transparency International (CC BY-ND 4.0, scores and ranks unchanged), the ND-GAIN Country Index from the University of Notre Dame (free and open-access, cited).
- Gap to the index of US index funds: Form N-CEN data sets from the SEC.
- Fed rate projections (dot plot): Summary of Economic Projections from the Federal Reserve.
- Policy rates: history per country and the latest rate moves from the BIS (central bank policy rates, source: BIS).
- Debt sustainability: government revenue, interest payments, nominal growth, reserves and short-term external debt from the World Bank (CC BY 4.0), government debt from the IMF World Economic Outlook.
- Geopolitical risk and policy uncertainty: Geopolitical Risk Index by Caldara and Iacoviello (CC BY), Economic Policy Uncertainty by Baker, Bloom and Davis (CC BY 4.0). Conflicts since 1946: UCDP/PRIO Armed Conflict Dataset (CC BY 4.0). Industry P/E, the companies per industry and implied equity risk premium: Aswath Damodaran, NYU Stern. Tone of coverage: GDELT Project.
- Look-back on warning signs: Robert Shiller's online data, OECD (CC BY 4.0), Federal Reserve Bank of Chicago, BLS.
- Factor breakdown: Kenneth R. French Data Library (Copyright Eugene F. Fama and Kenneth R. French) and Global Factor Data by Jensen, Kelly and Pedersen (CC BY-NC 4.0), both fetched on the device.
- Look-back of the stock finder and index membership on stock pages: members of the S&P 500 since 1996 from fja05680/sp500 (MIT, Copyright (c) 2019-2020 Farrell J. Aultman), members of the Nasdaq-100 since 2007 from jmccarrell/n100tickers (MIT, Copyright (c) 2021 - 2025 Jeff McCarrell).
- The recession probability from the yield curve: Federal Reserve Bank of New York (© Federal Reserve Bank of New York, Terms of Use at newyorkfed.org), with the recession months as dated by the NBER.
- Running estimate of US growth in the current quarter (GDPNow): © Federal Reserve Bank of Atlanta, read from the spreadsheet on atlantafed.org, with FRED as fallback (copyrighted, citation required; fetched on the device, not bundled, not stored).
- FRED series are shown with the citation FRED asks for (owner, series, retrieved from FRED, Federal Reserve Bank of St. Louis) and are held in memory only while a view is open, never stored.
- Sentiment and markets: CNN Fear & Greed Index (unofficial interface), alternative.me, AAII, Cboe, Cboe Futures Exchange (VX futures settlement prices for the VIX futures curve), CFTC (Commitments of Traders), US Treasury, ECB, Deutsche Bundesbank, Bank of England, Bank of Canada, Ministry of Finance Japan, Norges Bank, BLS, FRED (including the ICE BofA high-yield spread of ICE Data Indices and University of Michigan consumer sentiment from the Surveys of Consumers), EIA, TSA, U.S. Drought Monitor, World Bank, ApeWisdom, Reddit (own access) and the Arctic Shift archive, Wikimedia.
- Party, committees and current members of Congress: unitedstates/congress-legislators and Wikidata (CC0). Profile pictures: U.S. Government Publishing Office (public domain, bundled with the app) and Wikimedia Commons.
- Data status: Profile > Advanced > Data status shows the age and origin of each group of maintained data (built in, fetched by the app) and updates investors and insiders on request. With a contact address under Access keys the app refreshes investor holdings (13F) and insider filings from the SEC by itself; the newer state always wins. `tools/daten/alles_aktualisieren.py` renews the bundle files for the maintainer (see `tools/daten/README.md`).
- Fallback order: each kind of data (price, history, search, profile, dividends, options and more) has a fixed order of sources per asset class, listed under Profile > Data sources with the state of each source. Prices fall back from Yahoo Finance without a key to Kraken and Binance (crypto in this order) and to the ECB reference rates and Frankfurter (exchange rates), and with your own keys to Finnhub, Massive, Tiingo and Twelve Data. Every source can be switched off on the same page, the main source included; the app then skips it and shows a notice. A price that does not come from the main source names its source.
- More fallbacks when Yahoo returns nothing, only from sources that allow automated access: key figures of US stocks calculated from SEC filings (P/E, P/B, margins, market cap from price times shares, marked as calculated), search from the SEC ticker list and CoinGecko (Powered by CoinGecko), news from SEC 8-K filings, large holders from SEC Schedule 13D and 13G filings, trends from CoinGecko and the most read company articles of Wikipedia.
- Earnings call transcripts (optional): the dataset defeatbeta/yahoo-finance-data on Hugging Face (ODC-By 1.0); the texts come from Yahoo Finance, which does not allow its data to be redistributed. The 2.3 GB file stock_earning_call_transcripts.parquet is neither part of the repository nor of the app, and the app does not download it. The guide and the sheet of a quarter link to its page on Hugging Face; you download it in the browser and import it with "Import file" (or under your own data). The app reads it group by group without loading it whole, keeps the latest quarters of about 550 companies (roughly 20 MB) and can delete them again, after which the large file can be deleted too. More recent calls come from the exhibits of SEC filings.
- Optional with your own key: The Guardian, Finnhub (also prices of US stocks and crypto, tried first when the main price source returns nothing, and the report days of stocks outside the US through their ADR or OTC ticker; with a key the open page, portfolio and watchlist values stream live over WebSocket, at most 50 symbols, personal use only), Alpha Vantage, DeepL, Reddit, CourtListener, Bluesky, USPTO, GIE AGSI+, ENTSO-E (wholesale power prices per country on the country sheet), EODHD, Massive (formerly Polygon.io), Tiingo and Twelve Data (fallbacks for US prices, tried in this order when the main price source returns nothing; Tiingo also supplies splits and dividends). Explain assistant: Anthropic or any OpenAI-compatible provider. The same page collects everything you load, read in or open in the browser yourself.

The app is not affiliated with any of these providers. After installation the app contacts GitHub only for the daily check for a new version, through the GitHub API. The requests carry no personal data. Data and images that once came from GitHub are bundled at build time, so new data arrives with a new app version. Most other requests send a standard Chrome User-Agent string. Wikimedia requests carry only the app name and version, as the Wikimedia User-Agent policy asks. SEC requests carry the app name and a contact address in the User-Agent: a random placeholder on the reserved domain example.org is generated once per installation, a contact address you enter under Access replaces it and goes only to the SEC, and without a valid address the app sends no SEC requests.

The app is not investment advice. The portfolio is virtual. The app does not collect usage data, and all data stays on the device. The optional explain assistant sends the figures of the open page, without your portfolio, and matching excerpts of the already loaded annual report and call transcript to the provider you set up.
</details>

## Disclaimer

Please read this carefully before using the app.

- **Not affiliated.** Tryfolio is not affiliated with, endorsed by or connected to Yahoo, Inc. Yahoo!, Y! and Yahoo Finance are registered trademarks of Yahoo, Inc. The same applies to every other service named in this repository: all names and logos belong to their owners.
- **Unofficial interfaces.** Prices and other market data come from unofficial endpoints meant for web browsers (Yahoo Finance) and from other third-party services. They can change, be delayed, incomplete, blocked or stop working at any time without notice.
- **Research and educational use.** The app is meant for personal research, practice and education. Yahoo Finance does not allow its data to be redistributed (help.yahoo.com/kb/SLN2352.html).
- **Terms of use.** Every source has its own terms. You are solely responsible for using the app in line with them. Sources with such terms are off until you switch them on and confirm a notice in the app (Data sources page), and the tutorial explains it.
- **Third-party services and press content.** Every service, exchange and publisher named in this repository has its own terms of use and its own rights, and none of them is affiliated with Tryfolio. News, data and logos stay with their owners. The app fetches feeds and data on your device for personal, non-commercial use, shows the headline, the excerpt from the feed and the link to the original, for many sources also the article as text loaded on your device. Some publishers allow their feeds for private use only, so check their terms before you rely on a source. This notice does not replace any permission, it states the purpose and that there is no connection.
- **Not financial advice.** The app and its data are not investment advice and should be verified before they are used to trade. The portfolio is virtual.
- **No warranty.** The software is provided "as is", without warranty of any kind, express or implied, see [LICENSE](LICENSE), sections 15 and 16. The authors are liable only for intent and gross negligence and for injury to life, body or health.

## Privacy

- No accounts, no servers of its own, no analytics or advertising. Your portfolio and settings stay on the device, API keys are stored encrypted in the system keystore.
- Requests go directly from the device to the services listed under Data sources, which see the IP address. The app sends no usage data. The explain assistant sends the figures of the open page, without your portfolio, and matching excerpts of the already loaded annual report and call transcript to the provider you set up yourself.
- Insider reports of company managers (SEC Form 4, managers' transactions under Art. 19 MAR from BaFin, Finansinspektionen, AMF, AFM, SIX Exchange Regulation and further regulators and exchanges) are loaded by the device directly from the authorities and stored only locally. The app ships no names from insider reports.
- Financial and securities disclosures of members of the US Congress and the US administration (Clerk of the House, Senate eFD, Office of Government Ethics) and the portraits (U.S. Government Publishing Office, Wikimedia Commons) are included with the app and replaced with every new version. Only name, role and transactions are shown, no addresses. Purpose: following publicly reported transactions. Legal basis: legitimate interest, Art. 6(1)(f) GDPR.
- Retention: fetched reports stay on the device until you clear the app data or uninstall the app. "Reset portfolio" deletes positions, orders, savings plans, price alerts and bookings.
- The controller is regard2462 (GitHub). To request access, correction, objection or erasure of an entry, open an issue in this repository. No email or name is needed. You can also lodge a complaint with a data protection authority.

## Reporting a bug

Open an issue in this repository and attach the error report. You find it at the very bottom of Profile › About, as the last line "Error report" (also reachable through the settings search). Share it on Android or save it as a file on desktop. The report is created on the device only and is never sent automatically. It lists the version, the system, the state of the data sources and the most recent errors. It contains no portfolio, amounts, names, keys or file paths with user names. Read it before you attach it.

## Licence

Free and open source software (FOSS) under the GNU Affero General Public License, version 3 or later (AGPL-3.0-or-later), see [LICENSE](LICENSE). Anyone who passes on the app or a modified version, including as a network service, must make the source code available under the same licence.

The bundled photos, the screenshots in `docs/bilder` and the data loaded at runtime keep their own licences and terms. Authors, licences and sources are listed in [NOTICE](NOTICE).

The libraries inside the app packages keep their own licences as well (Apache 2.0, BSD, MIT, MPL 2.0 and, for the Java runtime of the desktop packages, GPL 2.0 with the Classpath Exception). They are listed in [NOTICE](NOTICE), their full licence texts are in [THIRD_PARTY_LICENSES.txt](THIRD_PARTY_LICENSES.txt) and in the app under About.

---

<p align="center"><a href="https://buymeacoffee.com/regard2462"><img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" height="40" alt="Buy me a coffee"></a></p>
