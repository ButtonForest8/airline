//the Insolvency tab of the Financing page: overdue payments and bankruptcy protection
var insolvencyPlanRequestId = 0

function loadInsolvency() {
	$.getJSON("airlines/" + activeAirline.id + "/insolvency")
		.done(showInsolvency)
		.fail(function(jqXHR) {
			$("#insolvencyStatus").text(errorMessage(jqXHR, "Insolvency information is unavailable right now."))
		})
}

//disabling a button twice would lose what it does, so it is always enabled first
function setButtonRejection($button, rejection) {
	enableButton($button)
	if (rejection) disableButton($button, rejection)
}

function countWeeks(weeks) {
	return weeks + (weeks === 1 ? " week" : " weeks")
}

function showInsolvency(insolvency) {
	var inTrouble = insolvency.protected || insolvency.totalOverdue > 0 || insolvency.overdraft > 0
	$("#financeInsolvency").toggleClass("warning", inTrouble)
		.text(insolvency.protected ? "Under protection" : insolvency.totalOverdue > 0 ? dollars(insolvency.totalOverdue) + " overdue"
			: insolvency.overdraft > 0 ? "Out of cash" : "All bills paid")

	var status
	if (insolvency.protected) {
		status = (insolvency.involuntary ? "Your creditors put you under bankruptcy protection. " : "You are under bankruptcy protection. ") +
			"Old debts stand still, but new rent and running costs have to be paid. Agree on a plan within " + countWeeks(insolvency.weeksLeft) +
			", or the airline is liquidated."
	} else if (insolvency.totalOverdue > 0) {
		status = "Your cash does not cover all payments. Overdue amounts cost 10% interest a year and are paid as soon as there is cash, rent first."
	} else {
		status = "Nothing is overdue."
	}
	if (insolvency.overdraft > 0) {
		status += " Suppliers are owed " + dollars(insolvency.overdraft) + " and " +
			(insolvency.protected ? "force a liquidation" : "go to court") + " above " + dollars(insolvency.supplierCredit) + "."
	}
	$("#insolvencyStatus").text(status)

	fillTable("#arrearsTable", groupArrears(insolvency.arrears), "Nothing overdue", function(entry) {
		return [tableCell((entry.count > 1 ? entry.count + " x " : "") + entry.label + (entry.returned ? " (airplane returned)" : "")),
			tableCell(dollars(entry.amount), "right"), tableCell(entry.weeksOverdue === 0 ? "Since this week" : countWeeks(entry.weeksOverdue), "right"),
			tableCell(entry.consequence ? entry.consequence + (entry.weeksLeft > 0 ? " in " + countWeeks(entry.weeksLeft) : " this week") : "Settled by the plan")]
	})

	$("#filingSection").toggle(!insolvency.protected)
	$("#planSection, #handBackSection").toggle(insolvency.protected)
	if (insolvency.protected) {
		showCreditorPlan(insolvency)
		showHandBacks(insolvency.leases)
	} else {
		$("#filingWeeks").text(insolvency.protectionWeeks)
		$("#filingPause").text(insolvency.weeksBetweenFilings)
		setButtonRejection($("#fileProtectionButton"), insolvency.filingRejection)
	}
}

//ten airplanes of a type that are equally late are one line
function groupArrears(arrears) {
	var groups = {}
	$.each(arrears, function(index, entry) {
		var key = [entry.label, entry.weeksOverdue, entry.returned].join("|")
		if (groups[key]) {
			groups[key].amount += entry.amount
			groups[key].count++
		} else {
			groups[key] = $.extend({ count: 1 }, entry)
		}
	})
	return $.map(groups, function(group) { return group })
}

function promptFileProtection() {
	promptConfirm("File for bankruptcy protection? Your credit rating drops to the lowest grade, and creditors will probably end up owning a large part of your airline.", function() {
		sendInsolvencyRequest('POST', "", {})
	})
}

function sendInsolvencyRequest(type, path, data) {
	$("#insolvencyError").text("")
	$.ajax({
		type: type,
		url: "airlines/" + activeAirline.id + "/insolvency" + path,
		data: JSON.stringify(data),
		contentType: 'application/json; charset=utf-8',
		dataType: 'json',
		success: function() {
			refreshPanels(activeAirline.id)
			showBankCanvas()
			checkPendingActions()
		},
		error: function(jqXHR) {
			$("#insolvencyError").text(errorMessage(jqXHR, "Something went wrong, try again."))
		}
	})
}

function showHandBacks(leases) {
	fillTable("#handBackTable", leases, "No leased airplanes", function(lease) {
		var $button = $("<div class='button'>Hand Back</div>").click(function() {
			promptConfirm("Hand back this " + lease.model + "? The lessor keeps the deposit and adds " + dollars(lease.claim) + " to your old debts." +
				(lease.inUse ? " It is taken off its routes." : ""), function(airplaneId) {
				sendInsolvencyRequest('DELETE', "/leases/" + airplaneId)
			}, lease.airplaneId)
		})
		return [tableCell(lease.model), tableCell(lease.inUse ? "Yes" : "No"), tableCell(dollars(lease.weeklyRent), "right"),
			tableCell(countWeeks(lease.remainingWeeks), "right"), tableCell(dollars(lease.claim), "right"), $("<div class='cell' align='right'></div>").append($button)]
	})
}

function showCreditorPlan(insolvency) {
	$("#planClaims").text(dollars(insolvency.claims))
	$("#planLiquidation").text(dollars(insolvency.liquidationProceeds))
	$("#planCashFlow").text(dollars(insolvency.weeklyCashFlow)).toggleClass("warning", insolvency.weeklyCashFlow < 0)
	$("#planShare").attr("max", insolvency.maxSharePercent)

	var suggestion = insolvency.suggestion
	$("#planSuggestion").text(suggestion
		? "Creditors would accept a plan that keeps " + suggestion.debtPercent + "% of the debt and gives them " + suggestion.sharePercent + "% of the shares."
		: "No plan works at the moment, because the airline loses too much cash. Cut losing routes and hand back airplanes you do not need.")
	$("#planSuggestionButton").toggle(!!suggestion).off("click").click(function() { setPlan(suggestion) })
	if (!$("#planSection").data("initialized")) {
		$("#planSection").data("initialized", true)
		setPlan(suggestion || { debtPercent: 50, sharePercent: 50, termWeeks: insolvency.terms[insolvency.terms.length - 1] })
	} else {
		previewPlan()
	}
}

function setPlan(plan) {
	$("#planDebt").val(plan.debtPercent)
	$("#planShare").val(plan.sharePercent)
	$("#planTerm").val(plan.termWeeks)
	previewPlan()
}

function currentPlan() {
	return { debtPercent: parseInt($("#planDebt").val()), sharePercent: parseInt($("#planShare").val()), termWeeks: parseInt($("#planTerm").val()) }
}

function previewPlan() {
	var plan = currentPlan()
	var requestId = ++insolvencyPlanRequestId
	$("#planDebtValue").text(plan.debtPercent + "%")
	$("#planShareValue").text(plan.sharePercent + "%")
	setButtonRejection($("#submitPlanButton"), "Checking the plan")
	$.getJSON("airlines/" + activeAirline.id + "/insolvency/plan", plan)
		.done(function(outcome) {
			if (requestId !== insolvencyPlanRequestId) return
			fillTable("#planVotesTable", outcome.votes, "No creditors", function(vote) {
				return [tableCell(vote.name), tableCell(dollars(vote.claim), "right"), tableCell(dollars(vote.inLiquidation), "right"),
					tableCell(dollars(vote.newDebt), "right"), tableCell(dollars(vote.shares), "right"),
					tableCell(vote.accepts ? "Accept" : "Reject").toggleClass("warning", !vote.accepts)]
			})
			$("#planPayments").text(dollars(outcome.weeklyPayments))
			$("#planProjectedCash").text(dollars(outcome.projectedCash)).toggleClass("warning", outcome.projectedCash < 0)
			$("#planObjections").empty().append($.map(outcome.objections, function(objection) { return $("<p class='warning'></p>").text(objection + ".")[0] }))
			setButtonRejection($("#submitPlanButton"), outcome.objections[0])
		})
		.fail(function(jqXHR) {
			if (requestId !== insolvencyPlanRequestId) return
			$("#planObjections").text(errorMessage(jqXHR, "The plan could not be checked."))
		})
}

function promptSubmitPlan() {
	var plan = currentPlan()
	promptConfirm("Leave bankruptcy protection with this plan? Creditors get " + plan.sharePercent + "% of the airline, and " + plan.debtPercent + "% of the old debt remains.", function() {
		sendInsolvencyRequest('POST', "/plan", plan)
	})
}
