var loadedLoans = {}

function showBankCanvas() {
	setActiveDiv($("#bankCanvas"))
	highlightTab($('.bankCanvasTab'))
	loadInterestRateChart()
	loadNewLoanDetails() 
    loadOutstandingLoans()
	loadBondMarket()
	loadOutstandingBonds()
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
			$("#bondOfferRejection").text(jqXHR.responseText || errorThrown)
			$("#issueBondButton").prop("disabled", true)
		}
	})
}

function previewBondOffer() {
	var amount = parseInt($("#newBondAmount").val())
	var term = parseInt($("#newBondTerm").val())
	var url = "airlines/" + activeAirline.id + "/bond-offer"
	$("#bondOfferPreview").text("Estimating market yield...")
	$("#bondOfferRejection").text("")
	$("#issueBondButton").prop("disabled", true)
	if (isNaN(amount) || isNaN(term)) {
		$("#bondOfferPreview").text("Enter an amount and select a term to preview the market yield.")
		return
	}
	$.ajax({
		type: 'GET',
		url: url,
		data: { requestedAmount: amount, requestedTerm: term },
		dataType: 'json',
		success: function(offer) {
			$("#bondOfferPreview").text(
				"Estimated yield " + (offer.annualYield * 100).toFixed(2) + "% (SOFR " +
				(offer.sofr * 100).toFixed(2) + "%); investment-bank fee $" +
				commaSeparateNumber(offer.underwritingFee) + "; net proceeds $" +
				commaSeparateNumber(offer.netProceeds) + " next cycle; weekly coupon $" +
				commaSeparateNumber(offer.weeklyCoupon) + "."
			)
			$("#bondMarketCapacity").text('$' + commaSeparateNumber(offer.maxIssueAmount))
			$("#issueBondButton").prop("disabled", false)
		},
		error: function(jqXHR, textStatus, errorThrown) {
			var rejection = jqXHR.responseJSON && jqXHR.responseJSON.rejection
			$("#bondOfferPreview").text("No market quote is currently available.")
			$("#bondOfferRejection").text(rejection || jqXHR.responseText || errorThrown)
			if (jqXHR.responseJSON && jqXHR.responseJSON.maxIssueAmount !== undefined) {
				$("#bondMarketCapacity").text('$' + commaSeparateNumber(jqXHR.responseJSON.maxIssueAmount))
			}
		}
	})
}

function issueCorporateBond() {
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
			$("#bondOfferRejection").text(jqXHR.responseText || errorThrown)
			$("#issueBondButton").prop("disabled", true)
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
				row.append($("<div class='cell'></div>").text('$' + commaSeparateNumber(bond.principal)))
				row.append($("<div class='cell'></div>").text((bond.annualYield * 100).toFixed(2) + '%'))
				row.append($("<div class='cell'></div>").text('$' + commaSeparateNumber(bond.weeklyCoupon)))
				row.append($("<div class='cell'></div>").text('$' + commaSeparateNumber(bond.underwritingFee)))
				row.append($("<div class='cell'></div>").text(bond.status))
				row.append($("<div class='cell'></div>").text(bond.remainingTerm))
				var renewButton = $("<button type='button'></button>")
					.text(bond.autoRenew ? "Turn off" : "Turn on")
					.attr("title", bond.autoRenew
						? "Disable automatic refinancing at maturity"
						: "Refinance automatically at maturity if the market approves")
					.on("click", function() {
						setBondAutoRenew(bond.id, !bond.autoRenew)
					})
				row.append($("<div class='cell'></div>").append(renewButton))
				table.append(row)
			})
			if (bonds.length === 0) {
				table.append($("<div class='table-row'><div class='cell'>No bonds outstanding</div></div>"))
			}
		},
		error: function(jqXHR, textStatus, errorThrown) {
			$("#bondOfferRejection").text(jqXHR.responseText || errorThrown)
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
			$("#bondOfferRejection").text(jqXHR.responseText || errorThrown)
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

