var loadedLoans = {}

function showBankCanvas() {
	setActiveDiv($("#bankCanvas"))
	highlightTab($('.bankCanvasTab'))
	loadInterestRateChart()
	loadNewLoanDetails() 
    loadOutstandingLoans()
	loadBondMarket()
	loadOutstandingBonds()
	loadEquityMarket()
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
					: "Legacy listing without a ticker. Market price and valuation update each simulation cycle.")
				: "Privately held. Preview the IPO below to sell an initial 20% public float.")
			$("#equityTicker").text(market.ticker || (market.listed ? "Legacy listing" : "Not listed"))
			$("#equitySharePrice").text('$' + Number(market.sharePrice || (market.ipoOffer && market.ipoOffer.pricePerShare) || 0).toFixed(2))
			$("#equityMarketCap").text('$' + commaSeparateNumber(market.marketCapitalization || market.estimatedEquityValue || 0))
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
			plotEquityPriceChart(market.history || [], $("#equityPriceChart"))
			plotCapitalStructureChart(
				market.listed ? market.marketCapitalization : market.estimatedEquityValue,
				market.debt,
				$("#capitalStructureChart")
			)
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
			$("#equityMarketStatus").text(jqXHR.responseJSON && jqXHR.responseJSON.error || jqXHR.responseText || errorThrown)
		}
	})
}

//a finance action is a form (.table), a warning line and a button. The quote is shown as extra rows of the form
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
	var $table = $action.find('.table')
	$table.children('.quoteRow').remove()
	$.each(rows, function(index, entry) {
		var $row = $("<div class='table-row quoteRow'></div>")
		$row.append($("<div class='label'></div>").append($("<h5></h5>").text(entry[0] + ":")))
		$row.append($("<div class='value'></div>").text(entry[1]))
		$table.append($row)
	})
	$action.find('.warning').text(warning || "")
}

function dollars(amount) {
	return '$' + commaSeparateNumber(amount)
}

function percent(rate, decimals) {
	return (Number(rate || 0) * 100).toFixed(decimals) + '%'
}

function errorMessage(jqXHR, fallback) {
	return jqXHR.responseJSON && (jqXHR.responseJSON.error || jqXHR.responseJSON.rejection) || jqXHR.responseText || fallback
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
			$("#equityOfferStatus").text(jqXHR.responseJSON && jqXHR.responseJSON.error || jqXHR.responseText || "IPO rejected.")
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
				["Net cash", dollars(offer.netProceeds)]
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
			$("#equityOfferStatus").text(jqXHR.responseJSON && jqXHR.responseJSON.error || jqXHR.responseText || "Share issue rejected.")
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
			$("#equityOfferStatus").text(jqXHR.responseJSON && jqXHR.responseJSON.error || jqXHR.responseText || "Dividend rejected.")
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
			$("#equityOfferStatus").text(jqXHR.responseJSON && jqXHR.responseJSON.error || jqXHR.responseText || "Buyback rejected.")
		}
	})
}

function updateEquityActionsTable(actions) {
	var table = $("#equityActionsTable")
	table.children(".table-row").remove()
	$.each(actions, function(index, action) {
		var row = $("<div class='table-row'></div>")
		row.append($("<div class='cell'></div>").text(action.cycle))
		row.append($("<div class='cell'></div>").text(action.type.replace(/_/g, " ")))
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

function loadInterestRateChart() {
	var url = "loan-interest-rates"
	$.ajax({
		type: 'GET',
		url: url,
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(oilPrices) {
	    	plotLoanInterestRatesChart(oilPrices, $("#bankCanvas #loanInterestRateChart"))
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
			$("#simulatedSofr").text((market.sofr * 100).toFixed(2) + '%')
			$("#bondMarketCapacity").text('$' + commaSeparateNumber(market.maxIssueAmount))
			var amountInput = $("#newBondAmount")
			if (!amountInput.val() || parseInt(amountInput.val()) <= 0) {
				amountInput.val(Math.min(market.maxIssueAmount, 10000000))
			}
			previewBondOffer()
		},
		error: function(jqXHR, textStatus, errorThrown) {
			showQuote("#bondAction", [], errorMessage(jqXHR, errorThrown))
			$("#issueBondButton").addClass("disabled")
		}
	})
}

function previewBondOffer() {
	var quoteId = startQuote("#bondAction")
	var amount = parseInt($("#newBondAmount").val())
	var term = parseInt($("#newBondTerm").val())
	if (isNaN(amount) || isNaN(term)) {
		showQuote("#bondAction", [], "Enter an amount and select a term to preview the market yield.")
		return
	}
	$.ajax({
		type: 'GET',
		url: "airlines/" + activeAirline.id + "/bond-offer",
		data: { requestedAmount: amount, requestedTerm: term },
		dataType: 'json',
		success: function(offer) {
			if (!isLatestQuote("#bondAction", quoteId)) return
			showQuote("#bondAction", [
				["Estimated yield", percent(offer.annualYield, 2) + " (SOFR " + percent(offer.sofr, 2) + ")"],
				["Underwriting fee", dollars(offer.underwritingFee)],
				["Net proceeds next cycle", dollars(offer.netProceeds)],
				["Weekly coupon", dollars(offer.weeklyCoupon)]
			])
			$("#bondMarketCapacity").text(dollars(offer.maxIssueAmount))
			$("#issueBondButton").removeClass("disabled")
		},
		error: function(jqXHR, textStatus, errorThrown) {
			if (!isLatestQuote("#bondAction", quoteId)) return
			showQuote("#bondAction", [], errorMessage(jqXHR, errorThrown))
			if (jqXHR.responseJSON && jqXHR.responseJSON.maxIssueAmount !== undefined) {
				$("#bondMarketCapacity").text(dollars(jqXHR.responseJSON.maxIssueAmount))
			}
		}
	})
}

function issueCorporateBond() {
	promptConfirm(
		"Confirm issuing a " + $("#newBondTerm option:selected").text() + " bond of " + dollars(parseInt($("#newBondAmount").val())) + "?",
		submitCorporateBond
	)
}

function submitCorporateBond() {
	var url = "airlines/" + activeAirline.id + "/bonds"
	$.ajax({
		type: 'POST',
		url: url,
		data: {
			requestedAmount: parseInt($("#newBondAmount").val()),
			requestedTerm: parseInt($("#newBondTerm").val())
		},
		dataType: 'json',
		success: function(bond) {
			$("#bondIssueStatus").text(
				"Bond accepted at " + (bond.annualYield * 100).toFixed(2) + "% yield; investment-bank fee $" +
				commaSeparateNumber(bond.underwritingFee) + "; net proceeds $" +
				commaSeparateNumber(bond.netProceeds) + " arrive at the start of cycle " + bond.settlementCycle + "."
			)
			refreshPanels(activeAirline.id)
			loadBondMarket()
			loadOutstandingBonds()
		},
		error: function(jqXHR, textStatus, errorThrown) {
			showQuote("#bondAction", [], errorMessage(jqXHR, errorThrown))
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
			$.each(bonds, function(index, bond) {
				var row = $("<div class='table-row'></div>")
				row.append($("<div class='cell' align='right'></div>").text(dollars(bond.principal)))
				row.append($("<div class='cell' align='right'></div>").text(percent(bond.annualYield, 2)))
				row.append($("<div class='cell' align='right'></div>").text(dollars(bond.weeklyCoupon)))
				row.append($("<div class='cell' align='right'></div>").text(dollars(bond.underwritingFee)))
				row.append($("<div class='cell'></div>").text(bond.status))
				row.append($("<div class='cell' align='right'></div>").text(bond.remainingTerm))
				var $autoRenew = $("<input type='checkbox'>")
					.prop('checked', bond.autoRenew)
					.attr('title', "Refinance automatically at maturity if the market approves")
					.on('click', function() {
						setBondAutoRenew(bond.id, $(this).is(':checked'))
					})
				row.append($("<div class='cell' align='center'></div>").append($autoRenew))
				table.append(row)
			})
			if (bonds.length === 0) {
				table.append($("<div class='table-row'><div class='cell'>No bonds outstanding</div></div>"))
			}
		},
		error: function(jqXHR, textStatus, errorThrown) {
			$("#bondIssueStatus").text(errorMessage(jqXHR, errorThrown))
		}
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
			$("#bondIssueStatus").text(errorMessage(jqXHR, errorThrown))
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
		    	$("#newLoanAmountRow").hide()
		    	$('#newLoanAmount').val(0)
		    	$("#newLoanRejection").text(result.rejection)
		    	$("#newLoanRejectionSpan").show()
		    	$("#newLoanOptions").hide()
	    	} else {
	    		$('#newLoanMaxAmount').text('$' + commaSeparateNumber(result.maxAmount))
	    		$("#newLoanAmountRow").show()
		    	$('#newLoanAmount').val(result.maxAmount)
		    	$("#newLoanRejection").text("")
		    	$("#newLoanRejectionSpan").hide()
		    	loadLoanOptions(result.maxAmount)
		    	$("#newLoanOptions").show()
	    	}
	    	
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}

function loadLoanOptions(amount) {
	var url = "airlines/" + activeAirline.id + "/loan-options?loanAmount=" + amount
	$.ajax({
		type: 'GET',
		url: url,
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(loanOptions) {
	    	updateNewLoanOptionsTable(loanOptions)
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}

function updateNewLoanOptionsTable(loanOptions) {
	var optionsTable = $("#newLoanOptionsTable")
	optionsTable.children(".table-row").remove()
	$.each(loanOptions, function(index, loanOption) {
		var weeklyPayment = Math.ceil((loanOption.borrowedAmount + loanOption.interest) / loanOption.loanTerm)
		var interestRate = loanOption.interestRate * 100
		var row = $("<div class='table-row'></div>")
		row.append("<div class='cell' align='right'>" + '$' + commaSeparateNumber(loanOption.borrowedAmount) + "</div>")
		row.append("<div class='cell' align='right'>" + interestRate.toFixed(1)  + "%</div>")
		row.append("<div class='cell' align='right'>" + '$' + commaSeparateNumber(loanOption.interest) + "</div>")
		row.append("<div class='cell' align='right'>" + '$' + commaSeparateNumber(loanOption.remainingAmount) + "</div>")
		row.append("<div class='cell' align='right'>" + '$' + commaSeparateNumber(weeklyPayment) + " for " + loanOption.loanTerm + " weeks</div>")

		var loanFunction = function() {
		    var action = function() {
		        takeoutLoan(loanOption.borrowedAmount, loanOption.loanTerm)
            }

		    promptConfirm("Confirm taking out this loan with term " + loanOption.loanTerm + " weeks?", action)

		}
		var cell = $("<div class='cell'><img src='assets/images/icons/money--plus.png' title='Borrow with this Term' class='button'></div>").appendTo(row)
		cell.find('.button').click(loanFunction)
		optionsTable.append(row)
	});
}

function takeoutLoan(amount, term) {
	var url = "airlines/" + activeAirline.id + "/loans"
	$.ajax({
		type: 'POST',
		url: url,
		data: { 'requestedAmount' : parseInt(amount), 'requestedTerm': parseInt(term)} ,
	    dataType: 'json',
	    success: function(loan) {
	    	refreshPanels(activeAirline.id)
	    	showBankCanvas()
	    },
        error: function(jqXHR, textStatus, errorThrown) {
            console.log(JSON.stringify(jqXHR));
            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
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
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}

function updatedLoadedLoans(loans) {
	$.each(loans, function(index, loan) {
		loadedLoans[loan.id] = loan
	});
}


function updateOutstandingLoansTable() {
	var loansTable = $("#outstandingLoansTable")
	loansTable.children("div.table-row").remove()
	
	$.each(loadedLoans, function(index, loan) {
	    var interestRate = loan.interestRate * 100
		var row = $("<div class='table-row'></div>")
		row.append("<div class='cell' align='right'>" + '$' + commaSeparateNumber(loan.borrowedAmount) + "</div>")
		row.append("<div class='cell' align='right'>" + '$' + commaSeparateNumber(loan.interest) + "</div>")
		row.append("<div class='cell' align='right'>" + interestRate.toFixed(1) + "%</div>")
		row.append("<div class='cell' align='right'>" + '$' + commaSeparateNumber(loan.remainingAmount) + "</div>")
		row.append("<div class='cell' align='right'>" + '$' + commaSeparateNumber(loan.weeklyPayment) + " remaining " + loan.remainingTerm + " week(s)</div>")
		row.append("<div class='cell' align='right'>" + '$' + commaSeparateNumber(loan.earlyRepaymentFee) + "</div>")
		row.append("<div class='cell' align='right'>" + '$' + commaSeparateNumber(loan.earlyRepayment) + "</div>")
		if (loan.earlyRepayment <= activeAirline.balance) {
			row.append("<div class='cell'><img src='assets/images/icons/money--minus.png' title='Pay off early' class='button' onclick='repayLoan(" + loan.id + ")'/></div>")
		} else {
			row.append("<div class='cell'></div>")
		}
		
		loansTable.append(row)
	});
	
	if (jQuery.isEmptyObject(loadedLoans)) {
		var row = $("<div class='table-row'></div>")
		row.append("<div class='cell'>-</div>")
		row.append("<div class='cell' align='right'>-</div>")
		row.append("<div class='cell' align='right'>-</div>")
		row.append("<div class='cell' align='right'>-</div>")
		row.append("<div class='cell' align='right'>-</div>")
		row.append("<div class='cell' align='right'>-</div>")
		row.append("<div class='cell' align='right'>-</div>")
		row.append("<div class='cell'></div>")
		loansTable.append(row)
	}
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
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}

