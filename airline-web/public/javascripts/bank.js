var loadedLoans = {}
var loanOptionsRequestId = 0
var bondMarket //how much senior and junior debt the market takes, and why
var bondCurveRequestId = 0
var activeFinanceTab = "overview"
var activeShareAction = "issue"
var financeCharts = {} //by tab, the charts to draw once that tab is visible

function showBankCanvas() {
	setActiveDiv($("#bankCanvas"))
	highlightTab($('.bankCanvasTab'))
	showFinanceTab(activeFinanceTab)
	loadInterestRateChart()
	loadCredit()
	loadNewLoanDetails() 
    loadOutstandingLoans()
	loadBondMarket()
	loadOutstandingBonds()
	loadEquityMarket()
	loadInsolvency()
}

//for buttons elsewhere in the game that lead to the financing page
function openFinancing() {
	showBankCanvas()
	checkTutorial('bank')
}

function showFinanceTab(tab, shareAction) {
	activeFinanceTab = tab
	selectTab($("#bankCanvas > .financeTabs > .financeTab"), "tab", tab)
	$("#bankCanvas > .financePanel").hide().filter("[data-tab='" + tab + "']").show()
	showShareAction(shareAction || activeShareAction)
	drawFinanceCharts()
	checkTutorial(tab)
}

function showShareAction(action) {
	activeShareAction = action
	selectTab($("#publicEquityActions .financeTab"), "action", action)
	$("#publicEquityActions .shareAction").hide().filter("[data-action='" + action + "']").show()
}

function selectTab($tabs, key, value) {
	$tabs.each(function() {
		var isSelected = $(this).data(key) === value
		$(this).toggleClass("selected", isSelected).attr("aria-selected", isSelected)
	})
}

//charts take their size from the page, so one in a hidden tab has to wait until that tab is opened
function setFinanceChart(tab, name, draw) {
	financeCharts[tab] = financeCharts[tab] || {}
	financeCharts[tab][name] = draw
	if (tab === activeFinanceTab) drawFinanceCharts()
}

function drawFinanceCharts() {
	var charts = financeCharts[activeFinanceTab] || {}
	delete financeCharts[activeFinanceTab]
	$.each(charts, function(name, draw) { draw() })
}

function loadEquityMarket() {
	var url = "airlines/" + activeAirline.id + "/equity"
	$.ajax({
		type: 'GET',
		url: url,
		dataType: 'json',
		success: function(market) {
			$("#equityMarketStatus").text(market.listed
				? (market.ticker
					? "Publicly listed as " + market.ticker + ". Market price and valuation update each simulation cycle."
					: "Listed without a ticker. Market price and valuation update each simulation cycle.")
				: "Privately held. The figures below are estimates.")
			$("#equityMarketCapLabel").text(market.listed ? "Market capitalization:" : "Estimated equity value:")
			annotateTerms($("#equityMarketCapLabel").parent())
			updateShareOverview(market)
			$("#equityTicker").text(market.ticker || (market.listed ? "No ticker" : "Not listed"))
			$("#equitySharePrice").text('$' + Number(market.sharePrice || (market.ipoOffer && market.ipoOffer.pricePerShare) || 0).toFixed(2))
			$("#equityMarketCap").text(dollars(Math.round(market.marketCapitalization || market.estimatedEquityValue || 0)))
			$("#equityEnterpriseValue").text('$' + commaSeparateNumber(market.enterpriseValue || market.estimatedEnterpriseValue || 0))
			$("#equityShares").text(commaSeparateNumber(market.issuedShares || market.founderShares || 0))
			$("#equityPublicFloat").text(
				commaSeparateNumber(market.publicShares || 0) + " shares (" +
				Number(market.publicFloatPercent || 0).toFixed(1) + "%)"
			)
			$("#equityBookEquity").text('$' + commaSeparateNumber(market.bookEquity || 0))
			$("#equityDebt").text('$' + commaSeparateNumber(market.debt || 0))
			$("#equityFreeCashFlow").text(
				'$' + commaSeparateNumber(market.annualFreeCashFlow || 0) +
				" (" + Number(market.freeCashFlowWeeks || 0) + " weekly records)"
			)
			$("#equityRateAssumptions").text(
				(Number(market.riskFreeRate || 0) * 100).toFixed(2) + "% SOFR / " +
				(Number(market.wacc || 0) * 100).toFixed(2) + "% WACC"
			)
			$("#equityCostOfCapital").text(
				(Number(market.costOfEquity || 0) * 100).toFixed(2) + "% / " +
				(Number(market.costOfDebt || 0) * 100).toFixed(2) + "%"
			)
			$("#equityLeverageAssumptions").text(
				(Number(market.currentDebtWeight || 0) * 100).toFixed(1) + "% / " +
				(Number(market.targetDebtWeight || 0) * 100).toFixed(1) + "%"
			)
			$("#equityDistressAssumption").text(
				(Number(market.expectedDistressCost || 0) * 100).toFixed(2) + "% / " +
				(Number(market.valuationTaxRate || 0) * 100).toFixed(0) + "% modeled tax rate"
			)
			$("#privateEquityActions").toggle(!market.listed)
			$("#publicEquityActions").toggle(!!market.listed)
			setFinanceChart("shares", "price", function() {
				plotEquityPriceChart(market.history || [], $("#equityPriceChart"))
			})
			setFinanceChart("overview", "capitalStructure", function() {
				plotCapitalStructureChart(
					market.listed ? market.marketCapitalization : market.estimatedEquityValue,
					market.debt,
					market.leaseLiability,
					$("#capitalStructureChart")
				)
			})
			updateEquityActionsTable(market.actions || [])
			if (market.listed) {
				if (!$("#seasonedEquityAmount").val()) $("#seasonedEquityAmount").val(1000000)
				if (!$("#dividendPerShare").val()) $("#dividendPerShare").val("0.01")
				if (!$("#buybackAmount").val()) $("#buybackAmount").val(1000000)
				previewSeasonedOffer()
				previewDividend()
				previewBuyback()
			} else {
				previewIpoOffer()
			}
		},
		error: function(jqXHR, textStatus, errorThrown) {
			$("#equityMarketStatus").text(errorMessage(jqXHR, "Share information is unavailable right now."))
		}
	})
}

function updateFounderWealth(wealth) {
	var stake = Number(wealth.stakePercent).toFixed(1) + "%"
	$("#founderWealth").text(dollars(Math.round(wealth.total)))
	$("#founderWealthDetails").text("Your " + stake + " of the airline is worth " + dollars(Math.round(wealth.sharesValue)) +
		", and you have received " + dollars(Math.round(wealth.dividendsReceived)) + " in dividends.")
	$("#equityFounderStake").text(stake)
}

function updateShareOverview(market) {
	updateFounderWealth(market.founderWealth)
	$("#financeCash").text(dollars(market.cash))
	$("#financeShares").text(market.listed ? '$' + Number(market.sharePrice).toFixed(2) + " a share" : "Privately held")
	$("#overviewShares").text(market.listed
		? "$" + Number(market.sharePrice).toFixed(2) + " a share now"
		: "About " + dollars(market.ipoOffer.netProceeds) + " from an IPO")
	$("#overviewSharesButton").text(market.listed ? "Issue Shares" : "Go Public")
	$("#overviewPayouts").toggle(!!market.listed)
	$("#overviewDividend").text("Up to " + dollars(market.maximumDividendPayout))
	$("#overviewBuyback").text(commaSeparateNumber(market.publicShares || 0) + " public shares")
}

//a finance action is a form, a quote (.quoteTable), a warning line and a button
function startQuote(action) {
	var $action = $(action)
	var id = ($action.data('quoteId') || 0) + 1
	$action.data('quoteId', id)
	$action.find('.button').addClass('disabled')
	return id
}

//false if the input has changed since this quote was requested
function isLatestQuote(action, id) {
	return $(action).data('quoteId') === id
}

function showQuote(action, rows, warning) {
	var $action = $(action)
	fillQuoteTable($action.find('.quoteTable'), rows)
	$action.find('.warning').text(warning || "")
}

function fillQuoteTable($table, rows) {
	$table.empty()
	$.each(rows, function(index, entry) {
		var $row = $("<div class='table-row'></div>")
		$row.append($("<div class='label'></div>").append($("<h5></h5>").text(entry[0] + ":")))
		$row.append($("<div class='value'></div>").text(entry[1]))
		$table.append($row)
	})
	annotateTerms($table)
}

function dollars(amount) {
	return '$' + commaSeparateNumber(amount)
}

function percent(rate, decimals) {
	return (Number(rate || 0) * 100).toFixed(decimals) + '%'
}

function errorMessage(jqXHR, fallback) {
	if (jqXHR.responseJSON) return jqXHR.responseJSON.error || jqXHR.responseJSON.rejection || fallback
	//our own messages are plain text; anything else is the error page of a crash
	var isPlainText = (jqXHR.getResponseHeader("Content-Type") || "").indexOf("text/plain") === 0
	return isPlainText && jqXHR.responseText || fallback
}

function previewIpoOffer() {
	var quoteId = startQuote("#ipoAction")
	$.getJSON("airlines/" + activeAirline.id + "/equity/ipo-offer")
		.done(function(offer) {
			if (!isLatestQuote("#ipoAction", quoteId)) return
			var validTicker = /^[A-Z]{1,5}$/.test($("#ipoTicker").val().trim())
			showQuote("#ipoAction", [
				["New shares", commaSeparateNumber(offer.shares)],
				["Price per share", '$' + Number(offer.pricePerShare).toFixed(2)],
				["Gross proceeds", dollars(offer.grossProceeds)],
				["Underwriting fee", dollars(offer.underwritingFee)],
				["Net cash", dollars(offer.netProceeds)],
				["Your stake after", (100 - Number(offer.initialPublicFloatPercent)).toFixed(1) + '%'],
				["Enterprise value", dollars(offer.enterpriseValue)],
				["Equity value (less debt)", dollars(offer.equityValue)],
				["Annualized free cash flow", dollars(offer.annualFreeCashFlow) + " (" + offer.freeCashFlowWeeks + " weeks)"],
				["SOFR / WACC", percent(offer.riskFreeRate, 2) + " / " + percent(offer.wacc, 2)]
			], validTicker ? "" : "Enter a unique ticker of 1-5 letters before going public.")
			$("#issueIpoButton").toggleClass("disabled", !validTicker)
		})
		.fail(function(jqXHR) {
			if (!isLatestQuote("#ipoAction", quoteId)) return
			showQuote("#ipoAction", [], errorMessage(jqXHR, "IPO quote unavailable."))
		})
}

function issueIpo() {
	promptConfirm("Confirm the IPO and sell the initial public share offering?", submitIpo)
}

function submitIpo() {
	var ticker = $("#ipoTicker").val().trim()
	if (!/^[A-Z]{1,5}$/.test(ticker)) {
		$("#equityOfferStatus").text("Choose a ticker containing 1 to 5 letters.")
		return
	}
	$.ajax({
		type: 'POST',
		url: "airlines/" + activeAirline.id + "/equity/ipo",
		data: { ticker: ticker },
		dataType: 'json',
		success: function(result) {
			$("#equityOfferStatus").text(
				"IPO completed for " + result.ticker + ": net proceeds $" + commaSeparateNumber(result.action.cashAmount) +
				"; the public float now owns " + Number(result.publicFloatPercent).toFixed(1) + "%."
			)
			refreshPanels(activeAirline.id)
			showBankCanvas()
		},
		error: function(jqXHR) {
			$("#equityOfferStatus").text(errorMessage(jqXHR, "IPO rejected."))
		}
	})
}

function previewSeasonedOffer() {
	var quoteId = startQuote("#seasonedAction")
	var amount = parseInt($("#seasonedEquityAmount").val())
	if (isNaN(amount) || amount <= 0) {
		showQuote("#seasonedAction", [], "Enter an amount to preview the offer.")
		return
	}
	$.getJSON("airlines/" + activeAirline.id + "/equity/seasoned-offer", { requestedAmount: amount })
		.done(function(offer) {
			if (!isLatestQuote("#seasonedAction", quoteId)) return
			showQuote("#seasonedAction", [
				["New shares", commaSeparateNumber(offer.shares)],
				["Price per share", '$' + Number(offer.pricePerShare).toFixed(2) + " (" + percent(offer.discountRate, 1) + " discount)"],
				["Gross proceeds", dollars(offer.grossProceeds)],
				["Underwriting fee", dollars(offer.underwritingFee)],
				["Net cash", dollars(offer.netProceeds)],
				["Your stake after", Number(offer.founderPercentAfter).toFixed(1) + '%']
			], offer.cappedByShareLimit ? "Maximum shares per offering reached." : "")
			$("#issueSeasonedButton").removeClass("disabled")
		})
		.fail(function(jqXHR) {
			if (!isLatestQuote("#seasonedAction", quoteId)) return
			showQuote("#seasonedAction", [], errorMessage(jqXHR, "Offer unavailable."))
		})
}

function issueSeasonedEquity() {
	promptConfirm(
		"Confirm issuing new shares to raise $" + commaSeparateNumber(parseInt($("#seasonedEquityAmount").val())) + "?",
		submitSeasonedEquity
	)
}

function submitSeasonedEquity() {
	$.ajax({
		type: 'POST',
		url: "airlines/" + activeAirline.id + "/equity/seasoned",
		data: { requestedAmount: parseInt($("#seasonedEquityAmount").val()) },
		dataType: 'json',
		success: function(result) {
			$("#equityOfferStatus").text(
				"Shares issued: " + commaSeparateNumber(result.action.shares) +
				"; net proceeds $" + commaSeparateNumber(result.action.cashAmount) + "."
			)
			refreshPanels(activeAirline.id)
			showBankCanvas()
		},
		error: function(jqXHR) {
			$("#equityOfferStatus").text(errorMessage(jqXHR, "Share issue rejected."))
		}
	})
}

function previewDividend() {
	var quoteId = startQuote("#dividendAction")
	var perShare = parseFloat($("#dividendPerShare").val())
	if (isNaN(perShare) || perShare <= 0) {
		showQuote("#dividendAction", [], "Enter a dividend per share to preview the cash payout.")
		return
	}
	$.getJSON("airlines/" + activeAirline.id + "/equity/dividend-offer", { perShare: perShare })
		.done(function(quote) {
			if (!isLatestQuote("#dividendAction", quoteId)) return
			showQuote("#dividendAction", [
				["Total cash payout", dollars(quote.totalPayout)],
				["Available limit", dollars(quote.maximumPayout)]
			])
			$("#declareDividendButton").removeClass("disabled")
		})
		.fail(function(jqXHR) {
			if (!isLatestQuote("#dividendAction", quoteId)) return
			showQuote("#dividendAction", [], errorMessage(jqXHR, "Dividend quote unavailable."))
		})
}

function declareEquityDividend() {
	promptConfirm(
		"Confirm declaring a $" + Number($("#dividendPerShare").val()).toFixed(2) + " per-share dividend?",
		submitEquityDividend
	)
}

function submitEquityDividend() {
	$.ajax({
		type: 'POST',
		url: "airlines/" + activeAirline.id + "/equity/dividend",
		data: { perShare: $("#dividendPerShare").val() },
		dataType: 'json',
		success: function(result) {
			$("#equityOfferStatus").text(
				"Dividend declared: $" + Number(result.action.perShareAmount).toFixed(2) +
				" per share; company cash reduced by $" + commaSeparateNumber(-result.action.cashAmount) + "."
			)
			refreshPanels(activeAirline.id)
			showBankCanvas()
		},
		error: function(jqXHR) {
			$("#equityOfferStatus").text(errorMessage(jqXHR, "Dividend rejected."))
		}
	})
}

function previewBuyback() {
	var quoteId = startQuote("#buybackAction")
	var amount = parseInt($("#buybackAmount").val())
	if (isNaN(amount) || amount <= 0) {
		showQuote("#buybackAction", [], "Enter a budget to preview a repurchase.")
		return
	}
	$.getJSON("airlines/" + activeAirline.id + "/equity/buyback-offer", { requestedAmount: amount })
		.done(function(quote) {
			if (!isLatestQuote("#buybackAction", quoteId)) return
			showQuote("#buybackAction", [
				["Shares repurchased", commaSeparateNumber(quote.shares)],
				["Price per share", '$' + Number(quote.pricePerShare).toFixed(2)],
				["Total cost", dollars(quote.totalCost)],
				["Cycle limit", commaSeparateNumber(quote.maximumShares) + " shares"]
			])
			$("#buybackButton").removeClass("disabled")
		})
		.fail(function(jqXHR) {
			if (!isLatestQuote("#buybackAction", quoteId)) return
			showQuote("#buybackAction", [], errorMessage(jqXHR, "Buyback quote unavailable."))
		})
}

function repurchaseEquity() {
	promptConfirm(
		"Confirm repurchasing shares with a budget of $" + commaSeparateNumber(parseInt($("#buybackAmount").val())) + "?",
		submitEquityBuyback
	)
}

function submitEquityBuyback() {
	$.ajax({
		type: 'POST',
		url: "airlines/" + activeAirline.id + "/equity/buyback",
		data: { requestedAmount: parseInt($("#buybackAmount").val()) },
		dataType: 'json',
		success: function(result) {
			$("#equityOfferStatus").text(
				"Repurchased " + commaSeparateNumber(result.action.shares) +
				" shares for $" + commaSeparateNumber(-result.action.cashAmount) + "."
			)
			refreshPanels(activeAirline.id)
			showBankCanvas()
		},
		error: function(jqXHR) {
			$("#equityOfferStatus").text(errorMessage(jqXHR, "Buyback rejected."))
		}
	})
}

var EQUITY_ACTION_NAMES = { IPO: "IPO (first share sale)", SEASONED_EQUITY: "New shares sold", SHARE_BUYBACK: "Share buyback", DIVIDEND: "Dividend" }

function updateEquityActionsTable(actions) {
	var table = $("#equityActionsTable")
	table.children(".table-row").remove()
	$.each(actions, function(index, action) {
		var row = $("<div class='table-row'></div>")
		row.append($("<div class='cell'></div>").text(action.cycle))
		row.append($("<div class='cell'></div>").text(EQUITY_ACTION_NAMES[action.type] || action.type.replace(/_/g, " ")))
		row.append($("<div class='cell'></div>").text(commaSeparateNumber(action.shares)))
		row.append($("<div class='cell'></div>").text(
			(action.cashAmount < 0 ? "-$" : "$") + commaSeparateNumber(Math.abs(action.cashAmount))
		))
		table.append(row)
	})
	if (actions.length === 0) {
		table.append($("<div class='table-row'><div class='cell'>No corporate actions yet</div></div>"))
	}
}

function loadCredit() {
	$.getJSON("airlines/" + activeAirline.id + "/credit")
		.done(function(credit) {
			$("#creditRating").text(credit.rating || "NR")
				.toggleClass("investmentGrade", credit.investmentGrade)
			$("#financeCredit").text(credit.rating || "Not rated")
			var weeks = credit.weeksToReview + (credit.weeksToReview === 1 ? " week" : " weeks")
			var summary = credit.rating
				? (credit.investmentGrade ? "Investment grade" : "Speculative grade") + ", outlook " + credit.outlook.toLowerCase() + ". Next review in " + weeks + "."
				: "Not rated yet. Lenders treat you as " + credit.indicatedRating + " until your first review in " + weeks + "."
			if (credit.rating && credit.indicatedRating !== credit.rating) {
				summary += " The numbers point to " + credit.indicatedRating + "."
			}
			if (credit.cap) summary += " " + credit.cap + "."
			$("#creditSummary").text(summary)

			fillTable("#creditFactorsTable", credit.factors, "No figures yet", function(factor) {
				var $bar = $("<div class='creditScore'></div>").append($("<div></div>").css("width", Math.round(factor.score) + "%"))
				return [tableCell(factor.name).attr("title", factor.description), tableCell(factor.value, "right"), tableCell(factor.weight + "%", "right"),
					$("<div class='cell'></div>").attr("title", Math.round(factor.score) + " of 100").append($bar)]
			})
			fillTable("#covenantsTable", credit.covenants, "None", function(covenant) {
				return [tableCell(covenant.debt), tableCell(covenant.promise), tableCell(covenant.limit, "right"), tableCell(covenant.current, "right"),
					tableCell(covenant.status + ". " + covenant.detail).toggleClass("warning", isCovenantProblem(covenant))]
			})
			showFinanceAlerts(credit.covenants.filter(isCovenantProblem))
			fillTable("#ratingHistoryTable", credit.history, "No rating actions yet", function(action) {
				return [tableCell(action.cycle), tableCell(action.change || "First rating"),
					tableCell(action.previous ? action.previous + " to " + action.rating : action.rating)]
			})
		})
		.fail(function(jqXHR) {
			$("#creditSummary").text(errorMessage(jqXHR, "Credit rating unavailable."))
		})
}

function isCovenantProblem(covenant) {
	return ["OK", "Active", "Suspended"].indexOf(covenant.status) < 0
}

function showFinanceAlerts(covenants) {
	$("#financeAlerts").toggle(covenants.length > 0)
	$("#financeAlertList").empty().append($.map(covenants, function(covenant) {
		return $("<p class='warning'></p>").text(covenant.debt + ", " + covenant.promise.toLowerCase() + ": " + covenant.status + ". " + covenant.detail)[0]
	}))
	$("#financeCredit").toggleClass("warning", covenants.length > 0)
}

function tableCell(text, align) {
	var $cell = $("<div class='cell'></div>").text(text)
	return align ? $cell.attr("align", align) : $cell
}

function fillTable(table, entries, emptyText, toCells) {
	var $table = $(table)
	$table.children(".table-row").remove()
	$.each(entries, function(index, entry) {
		$table.append($("<div class='table-row'></div>").append(toCells(entry)))
	})
	if (entries.length === 0) {
		$table.append($("<div class='table-row'></div>").append(tableCell(emptyText)))
	}
	annotateTerms($table)
}

function bondChoice() {
	var isJunior = $("#newBondRanking").val() === "junior"
	return {
		debtLimit: !isJunior && $("#bondDebtLimit").is(":checked"),
		payoutLimit: !isJunior && $("#bondPayoutLimit").is(":checked"),
		noNewLoans: !isJunior && $("#bondNoNewLoans").is(":checked"),
		callable: $("#bondCallable").is(":checked"),
		junior: isJunior
	}
}

// junior bonds carry no covenants and only come with long terms
function updateBondRanking() {
	var isJunior = $("#newBondRanking").val() === "junior"
	$("#bondCovenantsRow").toggle(!isJunior)
	$("#newBondTerm option").each(function() {
		$(this).prop("disabled", isJunior && parseInt($(this).val()) < 260)
	})
	if ($("#newBondTerm option:selected").prop("disabled")) $("#newBondTerm").val("260")
	previewBondOffer()
}

function loadInterestRateChart() {
	var url = "loan-interest-rates"
	$.ajax({
		type: 'GET',
		url: url,
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(oilPrices) {
	    	setFinanceChart("overview", "interestRates", function() {
	    		plotLoanInterestRatesChart(oilPrices, $("#loanInterestRateChart"))
	    	})
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});


}

function loadBondMarket() {
	var url = "airlines/" + activeAirline.id + "/bond-market"
	$.ajax({
		type: 'GET',
		url: url,
		dataType: 'json',
		success: function(market) {
			bondMarket = market
			showBondCapacity(market.maxIssueAmount)
			$("#overviewBond").text(market.maxIssueAmount > 0 ? "Up to " + dollars(market.maxIssueAmount) : "Not available now")
			var amountInput = $("#newBondAmount")
			if (!amountInput.val() || parseInt(amountInput.val()) <= 0) {
				amountInput.val(Math.min(market.maxIssueAmount, 10000000))
			}
			previewBondOffer()
		},
		error: function(jqXHR, textStatus, errorThrown) {
			showQuote("#bondAction", [], errorMessage(jqXHR, "The bond market is unavailable right now."))
			$("#overviewBond").text("Unavailable right now")
			$("#issueBondButton").addClass("disabled")
		}
	})
}

function showBondCapacity(amount) {
	$("#bondMarketCapacity").text(dollars(amount)).toggleClass("warning", amount === 0)
}

//why the market takes this much of the selected kind of bond, and what stops it if it takes nothing
function explainBondCapacity() {
	if (!bondMarket) return
	var isJunior = $("#newBondRanking").val() === "junior"
	var capacity = isJunior ? bondMarket.junior : bondMarket.senior
	var other = isJunior ? bondMarket.senior : bondMarket.junior
	var isClosed = capacity.maxIssueAmount === 0
	var kind = isJunior ? "junior" : "senior"

	$("#bondCapacityTitle").text(isClosed ? "Why you cannot issue " + kind + " bonds now" : "Capacity for " + kind + " bonds")
	$("#bondCapacity .bondClosedReasons").toggle(isClosed).empty().append($.map(capacity.closedReasons, function(reason) {
		return $("<li></li>").text(reason + ".")[0]
	}))
	var help = []
	if (isClosed && other.maxIssueAmount > 0) {
		help.push("You can still issue " + (isJunior ? "senior" : "junior") + " bonds, up to " + dollars(other.maxIssueAmount) + ".")
	}
	if (isClosed && capacity.room < 1000000) help.push("Selling shares, repaying debt, returning leased aircraft or earning higher profits makes room for new bonds.")
	$("#bondCapacityHelp").text(help.join(" ")).toggle(help.length > 0)

	var rows = [
		["Cash", dollars(capacity.cash)],
		["Owned aircraft and facilities", dollars(capacity.ownedAssets)],
		["Leased aircraft", dollars(capacity.leasedAssets)],
		["Investors accept as debt", dollars(capacity.assetCredit) + " (" + percent(capacity.advanceRate, 0) + " of the above, for rating " + capacity.rating + ")"],
		["Plus two years of operating profit", dollars(capacity.profitCredit) + (capacity.annualOperatingProfit < 0 ? " (you are making a loss)" : "")],
		["Less what you already owe", dollars(capacity.debt) + " (with leases, and half of junior bonds)"],
		["Room for new debt", signedDollars(capacity.room) + (isJunior ? " (junior bonds use half their amount)" : "")]
	]
	if (capacity.debtLimitRoom !== null) rows.push(["Room under your bond debt limits", dollars(capacity.debtLimitRoom)])
	if (capacity.juniorRoom !== null) rows.push(["Room under the junior bond limit", dollars(capacity.juniorRoom) + " (15% of assets)"])
	fillQuoteTable($("#bondCapacity .quoteTable"), rows)
	$("#bondCapacity details").prop("open", isClosed)
}

function signedDollars(amount) {
	return (amount < 0 ? "-" : "") + dollars(Math.abs(amount))
}

//what bonds of this size would cost, also while the market is closed
function loadBondYieldCurve(amount) {
	var requestId = ++bondCurveRequestId
	var choice = bondChoice()
	$.getJSON("airlines/" + activeAirline.id + "/bond-yield-curve", {
		requestedAmount: amount || 0,
		debtLimit: choice.debtLimit,
		payoutLimit: choice.payoutLimit,
		noNewLoans: choice.noNewLoans,
		callable: choice.callable
	}).done(function(curve) {
		if (requestId !== bondCurveRequestId) return
		var hasCovenants = choice.debtLimit || choice.payoutLimit || choice.noNewLoans
		$("#bondYieldCurveNote").text("Estimated yields for a " + (choice.callable ? "callable " : "") + "bond of " + dollars(curve.principal) +
			(hasCovenants ? ". Senior includes the covenants you ticked." : ". Senior is without covenants."))
		setFinanceChart("bonds", "yieldCurve", function() {
			plotBondYieldCurve(curve, $("#bondYieldCurveChart"))
		})
	}).fail(function(jqXHR) {
		if (requestId !== bondCurveRequestId) return
		$("#bondYieldCurveNote").text(errorMessage(jqXHR, "The yield curve is unavailable right now."))
	})
}

function previewBondOffer() {
	var quoteId = startQuote("#bondAction")
	var amount = parseInt($("#newBondAmount").val())
	explainBondCapacity()
	loadBondYieldCurve(amount)
	var term = parseInt($("#newBondTerm").val())
	if (isNaN(amount) || isNaN(term)) {
		showQuote("#bondAction", [], "Enter an amount and select a term to preview the market yield.")
		return
	}
	$.ajax({
		type: 'GET',
		url: "airlines/" + activeAirline.id + "/bond-offer",
		data: $.extend({ requestedAmount: amount, requestedTerm: term }, bondChoice()),
		dataType: 'json',
		success: function(offer) {
			if (!isLatestQuote("#bondAction", quoteId)) return
			var extras = []
			if (offer.junior) extras.push(["Included for ranking last", percent(offer.juniorExtraYield, 2)])
			if (offer.firstCallAfter) extras.push(["Included for the right to call", percent(offer.callExtraYield, 2) + ", callable after " + offer.firstCallAfter + " weeks"])
			showQuote("#bondAction", [
				["Estimated yield", percent(offer.annualYield, 2) + " (SOFR " + percent(offer.sofr, 2) + ")"]
			].concat(extras, [
				["Underwriting fee", dollars(offer.underwritingFee)],
				["Net proceeds next cycle", dollars(offer.netProceeds)],
				["Weekly coupon", dollars(offer.weeklyCoupon)],
				["Covenants", offer.covenants.length ? offer.covenants.join(", ") + " (saves " + percent(offer.covenantDiscount, 2) + ")" : "None"],
				["Rating by the numbers after issue", offer.ratingAfter + " (leverage " + offer.leverageAfter + ")"]
			]))
			showBondCapacity(offer.maxIssueAmount)
			$("#issueBondButton").removeClass("disabled")
		},
		error: function(jqXHR, textStatus, errorThrown) {
			if (!isLatestQuote("#bondAction", quoteId)) return
			showQuote("#bondAction", [], errorMessage(jqXHR, "The bond quote is unavailable right now."))
			if (jqXHR.responseJSON && jqXHR.responseJSON.maxIssueAmount !== undefined) {
				showBondCapacity(jqXHR.responseJSON.maxIssueAmount)
			}
		}
	})
}

function issueCorporateBond() {
	promptConfirm(
		"Confirm issuing a " + $("#newBondTerm option:selected").text() + ($("#newBondRanking").val() === "junior" ? " junior" : " senior") + " bond of " + dollars(parseInt($("#newBondAmount").val())) + "?",
		submitCorporateBond
	)
}

function submitCorporateBond() {
	var url = "airlines/" + activeAirline.id + "/bonds"
	$.ajax({
		type: 'POST',
		url: url,
		data: $.extend({
			requestedAmount: parseInt($("#newBondAmount").val()),
			requestedTerm: parseInt($("#newBondTerm").val())
		}, bondChoice()),
		dataType: 'json',
		success: function(bond) {
			$("#bondIssueStatus").text(
				"Bond accepted at " + (bond.annualYield * 100).toFixed(2) + "% yield; investment-bank fee $" +
				commaSeparateNumber(bond.underwritingFee) + "; net proceeds $" +
				commaSeparateNumber(bond.netProceeds) + " arrive at the start of cycle " + bond.settlementCycle + "."
			)
			refreshPanels(activeAirline.id)
			loadCredit()
			loadNewLoanDetails()
			loadBondMarket()
			loadOutstandingBonds()
		},
		error: function(jqXHR, textStatus, errorThrown) {
			showQuote("#bondAction", [], errorMessage(jqXHR, "The bond could not be issued."))
			$("#issueBondButton").addClass("disabled")
		},
		beforeSend: function() {
			$('body .loadingSpinner').show()
		},
		complete: function() {
			$('body .loadingSpinner').hide()
		}
	})
}

function loadOutstandingBonds() {
	var url = "airlines/" + activeAirline.id + "/bonds"
	$.ajax({
		type: 'GET',
		url: url,
		dataType: 'json',
		success: function(bonds) {
			var table = $("#outstandingBondsTable")
			table.children(".table-row").remove()
			$("#financeBonds").text(outstandingText(bonds, "principal"))
			$.each(bonds, function(index, bond) {
				var row = $("<div class='table-row'></div>")
				row.append($("<div class='cell' align='right'></div>").text(dollars(bond.principal)))
				row.append($("<div class='cell' align='right'></div>").text(percent(bond.annualYield, 2)))
				row.append($("<div class='cell' align='right'></div>").text(dollars(bond.weeklyCoupon)))
				row.append($("<div class='cell'></div>").text(bond.status))
				row.append($("<div class='cell' align='right'></div>").text(bond.remainingTerm))
				var $autoRenew = $("<input type='checkbox'>")
					.prop('checked', bond.autoRenew)
					.attr('title', "Refinance automatically at maturity if the market approves")
					.on('click', function() {
						setBondAutoRenew(bond.id, $(this).is(':checked'))
					})
				row.append(tableCell(bond.terms.join(", ")))
				row.append($("<div class='cell' align='center'></div>").append($autoRenew))
				var $redeem = $("<div class='cell' align='right'></div>")
				if (bond.status === "Outstanding" && bond.redemptionAmount !== null) {
					$redeem.text(dollars(bond.redemptionAmount) + " ")
					if (bond.redemptionAmount <= activeAirline.balance) {
						$redeem.append($("<img src='assets/images/icons/money--minus.png' class='button'>")
							.attr("title", "Redeem now, including a " + redemptionCost(bond))
							.on("click", function() { redeemBond(bond) }))
					}
				}
				row.append($redeem)
				table.append(row)
			})
			if (bonds.length === 0) {
				table.append($("<div class='table-row'><div class='cell'>No bonds outstanding</div></div>"))
			}
		},
		error: function(jqXHR, textStatus, errorThrown) {
			$("#bondIssueStatus").text(errorMessage(jqXHR, "Your bonds could not be loaded."))
		}
	})
}

function outstandingText(debts, amountField) {
	var total = debts.reduce(function(sum, debt) { return sum + debt[amountField] }, 0)
	return debts.length ? dollars(total) + " outstanding" : "None"
}

function redemptionCost(bond) {
	return (bond.isMakeWhole ? "make-whole payment" : "call premium") + " of " + dollars(bond.redemptionPremium)
}

function redeemBond(bond) {
	promptConfirm("Redeem this " + dollars(bond.principal) + " bond now for " + dollars(bond.redemptionAmount) + ", including a " + redemptionCost(bond) + "?", function() {
		$.ajax({
			type: 'DELETE',
			url: "airlines/" + activeAirline.id + "/bonds/" + bond.id,
			success: function() {
				refreshPanels(activeAirline.id)
				showBankCanvas()
				$("#bondIssueStatus").text("Bond redeemed for " + dollars(bond.redemptionAmount) + ".")
			},
			error: function(jqXHR, textStatus, errorThrown) {
				$("#bondIssueStatus").text(errorMessage(jqXHR, "The bond could not be redeemed."))
			}
		})
	})
}

function setBondAutoRenew(bondId, enabled) {
	var url = "airlines/" + activeAirline.id + "/bonds/" + bondId + "/auto-renew"
	$.ajax({
		type: 'POST',
		url: url,
		data: { enabled: enabled },
		dataType: 'json',
		success: function() {
			$("#bondIssueStatus").text(
				enabled
					? "This bond will be refinanced at maturity if the market approves the new issue."
					: "Automatic bond refinancing is off."
			)
			loadOutstandingBonds()
		},
		error: function(jqXHR, textStatus, errorThrown) {
			$("#bondIssueStatus").text(errorMessage(jqXHR, "Auto-renewal could not be changed."))
		}
	})
}

function loadNewLoanDetails() {
	$('#newLoanMaxAmount').text('-')
	var url = "airlines/" + activeAirline.id + "/max-loan"
	$.ajax({
		type: 'GET',
		url: url,
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(result) {
	    	$("#newLoanOptionsTable").children("div.table-row").remove()
	    	
	    	if (result.rejection) {
		    	$('#newLoanMaxAmount').text('$0')
		    	$("#overviewLoan").text("Unavailable: " + result.rejection)
		    	$("#newLoanAmountRow, #newLoanCovenantsRow, #newLoanRatingRow").hide()
		    	$('#newLoanAmount').val(0)
		    	$("#newLoanRejection").text(result.rejection)
		    	$("#newLoanRejectionSpan").show()
		    	$("#newLoanOptions").hide()
	    	} else {
	    		$('#newLoanMaxAmount').text('$' + commaSeparateNumber(result.maxAmount))
	    		$("#overviewLoan").text("Up to " + dollars(result.maxAmount))
	    		$("#newLoanAmountRow, #newLoanCovenantsRow, #newLoanRatingRow").show()
		    	$('#newLoanAmount').val(result.maxAmount)
		    	$("#newLoanRejection").text("")
		    	$("#newLoanRejectionSpan").hide()
		    	loadLoanOptions(result.maxAmount)
		    	$("#newLoanOptions").show()
	    	}
	    	
	    },
        error: function(jqXHR) {
	    	$("#loanStatus").text(errorMessage(jqXHR, "The bank is unavailable right now."))
	    }
	});
}

function loadLoanOptions(amount) {
	var url = "airlines/" + activeAirline.id + "/loan-options"
	var requestId = ++loanOptionsRequestId
	$.ajax({
		type: 'GET',
		url: url,
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    data: { loanAmount: amount, leverageCovenant: $("#loanLeverageCovenant").is(":checked"), cashCovenant: $("#loanCashCovenant").is(":checked") },
	    success: function(quote) {
	    	if (requestId !== loanOptionsRequestId) return
	    	$("#loanStatus").text("")
	    	updateLoanCovenantChoice("#loanLeverageCovenant", "Leverage cap", quote.leverageCovenant)
	    	updateLoanCovenantChoice("#loanCashCovenant", "Minimum cash", quote.cashCovenant)
	    	$("#newLoanRatingAfter").text(quote.ratingAfter + " (leverage " + quote.leverageAfter + ")")
	    	updateNewLoanOptionsTable(quote.options)
	    },
        error: function(jqXHR) {
	    	if (requestId !== loanOptionsRequestId) return
	    	updateNewLoanOptionsTable([])
	    	$("#newLoanRatingAfter").text("-")
	    	var fallback = "Enter an amount up to the available loan."
	    	$("#loanStatus").text(jqXHR.status === 400 ? fallback : errorMessage(jqXHR, fallback))
	    }
	});
}

function updateLoanCovenantChoice(checkbox, name, covenant) {
	var $checkbox = $(checkbox)
	$checkbox.prop("disabled", !covenant.terms)
	if (!covenant.terms) $checkbox.prop("checked", false)
	$checkbox.next("span").text(covenant.terms
		? name + " " + covenant.terms + " (saves " + percent(covenant.discount, 2) + ")"
		: name + ": " + covenant.unavailable)
}

function updateNewLoanOptionsTable(loanOptions) {
	var optionsTable = $("#newLoanOptionsTable")
	optionsTable.children(".table-row").remove()
	$.each(loanOptions, function(index, loanOption) {
		var weeklyPayment = Math.ceil((loanOption.borrowedAmount + loanOption.interest) / loanOption.loanTerm)
		var interestRate = loanOption.interestRate * 100
		var row = $("<div class='table-row'></div>")
		row.append(tableCell(loanOption.loanTerm + " weeks", "right"))
		row.append("<div class='cell' align='right'>" + interestRate.toFixed(2)  + "%</div>")
		row.append(tableCell(dollars(weeklyPayment), "right"))
		row.append("<div class='cell' align='right'>" + '$' + commaSeparateNumber(loanOption.interest) + "</div>")
		row.append("<div class='cell' align='right'>" + '$' + commaSeparateNumber(loanOption.remainingAmount) + "</div>")

		var loanFunction = function() {
		    var action = function() {
		        takeoutLoan(loanOption.borrowedAmount, loanOption.loanTerm)
            }

		    promptConfirm("Confirm taking out this loan with term " + loanOption.loanTerm + " weeks?", action)

		}
		var cell = $("<div class='cell' align='right'><div class='button'>Borrow</div></div>").appendTo(row)
		cell.find('.button').click(loanFunction)
		optionsTable.append(row)
	});
}

function takeoutLoan(amount, term) {
	var url = "airlines/" + activeAirline.id + "/loans"
	$.ajax({
		type: 'POST',
		url: url,
		data: {
			'requestedAmount' : parseInt(amount),
			'requestedTerm': parseInt(term),
			'leverageCovenant': $("#loanLeverageCovenant").is(":checked"),
			'cashCovenant': $("#loanCashCovenant").is(":checked")
		},
	    dataType: 'json',
	    success: function(loan) {
	    	refreshPanels(activeAirline.id)
	    	showBankCanvas()
	    },
        error: function(jqXHR) {
	    	$("#loanStatus").text(errorMessage(jqXHR, "The loan could not be taken out."))
	    },
        beforeSend: function() {
            $('body .loadingSpinner').show()
        },
        complete: function(){
            $('body .loadingSpinner').hide()
        }
	});
}


function loadOutstandingLoans() {
	$("#existingLoanDetails").fadeOut(200)
	loadOutstandingLoansTable()
}

function loadOutstandingLoansTable() {
	var url = "airlines/" + activeAirline.id + "/loans"
	loadedLoans = {}
	$.ajax({
		type: 'GET',
		url: url,
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(loans) {
	    	updatedLoadedLoans(loans)
	    	updateOutstandingLoansTable()
	    },
        error: function(jqXHR) {
	    	$("#loanStatus").text(errorMessage(jqXHR, "Your loans could not be loaded."))
	    }
	});
}

function updatedLoadedLoans(loans) {
	$.each(loans, function(index, loan) {
		loadedLoans[loan.id] = loan
	});
}


function updateOutstandingLoansTable() {
	var loans = Object.values(loadedLoans)
	$("#financeLoans").text(outstandingText(loans, "borrowedAmount"))
	fillTable("#outstandingLoansTable", loans, "No loans outstanding", function(loan) {
		var $repay = tableCell(dollars(loan.earlyRepayment) + " ", "right").attr("title", "Including a fee of " + dollars(loan.earlyRepaymentFee))
		if (loan.earlyRepayment <= activeAirline.balance) {
			$repay.append($("<img src='assets/images/icons/money--minus.png' title='Pay off early' class='button'>")
				.on("click", function() { repayLoan(loan.id) }))
		}
		return [tableCell(dollars(loan.borrowedAmount), "right"),
			tableCell(percent(loan.interestRate, 2) + (loan.failedTests ? " +" + Math.min(loan.failedTests, 3) + "%" : ""), "right"),
			tableCell(dollars(loan.weeklyPayment), "right"),
			tableCell(loan.remainingTerm, "right"),
			tableCell(dollars(loan.remainingAmount), "right"),
			tableCell(loan.covenants.join(", ") || "None"),
			$repay]
	})
}

function repayLoan(loanId) {
	var url = "airlines/" + activeAirline.id + "/loans/" + loanId
	$.ajax({
		type: 'DELETE',
		url: url,
	    contentType: 'application/json; charset=utf-8',
	    success: function() {
	    	refreshPanels(activeAirline.id)
	    	showBankCanvas()
	    },
        error: function(jqXHR) {
	    	$("#loanStatus").text(errorMessage(jqXHR, "The loan could not be repaid."))
	    }
	});
}

