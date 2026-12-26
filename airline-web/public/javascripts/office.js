var loadedIncomes = {}
var loadedCashFlows = {}
var officeSheetPage = 0;
var loadedBalanceSheets = {}
var officeTaxRate = 0.21
var officeCurrentCycle = 0
var officePeriod;
var loadedOperatingStatistics = []
var activeOfficeTab = "overview"

var logoUploaderObj;
var liveryUploaderObj

$( document ).ready(function() {
	loadLogoTemplates()
//	$('#colorpicker1').farbtastic($('#logoColor1'));
//	$('#colorpicker2').farbtastic($('#logoColor2'));
	
//	var $box = $('#colorPicker1');
//    $box.tinycolorpicker();
//    var picker = $('#colorPicker1').data("plugin_tinycolorpicker");
//    picker.setColor("#000000");
//    $box.bind("change", function() {
//        generateLogoPreview()
//    });
//
//    $box = $('#colorPicker2');
//    $box.tinycolorpicker();
//    picker = $('#colorPicker2').data("plugin_tinycolorpicker");
//    picker.setColor("#FFFFFF");
//
//    $box.bind("change", function() {
//		generateLogoPreview()
//    });

    $('#logoModal .picker.color1').val("#000000")
    $('#logoModal .picker.color2').val("#FFFFFF")

    $('#logoModal .picker').change(function() {
        generateLogoPreview()
    });

    
    var $airlineColorPicker = $('#officeCanvas .airlineColor .picker')
    $airlineColorPicker.change(function() {
        setAirlineColor($(this).val())
    });



    populateBaseDetailsModal()
})

function showOfficeCanvas() {
	setActiveDiv($("#officeCanvas"))
	highlightTab($('.officeCanvasTab'))
	showOfficeTab(activeOfficeTab)

	updateAirlineDetails()
	loadCompetitionAuthorityStatus()
	loadSheets();
	//updateAirlineDelegateStatus($('#officeCanvas .delegateStatus'))
	updateAirlineAssets()
	updateCampaignSummary()
	updateChampionedCountriesDetails()
	updateChampionedAirportsDetails()
	updateServiceFundingDetails()
	updateAirplaneRenewalDetails()
	updateAirlineBases()
	updateMaintenanceLevelDetails()
	updateAirlineColorPicker()
	updateResetAirlineInfo()
	updateHeadquartersMap($('#officeCanvas .headquartersMap'), activeAirline.id)
	updateLiveryInfo()
	loadSlogan(function(slogan) { $('#officeCanvas .slogan').val(slogan)})
}

function showOfficeTab(tab) {
	activeOfficeTab = tab
	selectTab($("#officeCanvas > .financeTabs > .financeTab"), "tab", tab)
	$("#officeCanvas > .financePanel").hide().filter("[data-tab='" + tab + "']").show()
	updateIncomeChart()
	updateCashFlowChart()
	checkTutorial(tab)
}

function openAirlineMetrics() {
	activeOfficeTab = "metrics"
	showOfficeCanvas()
}

function loadCompetitionAuthorityStatus() {
    var $status = $("#officeCanvas .competitionAuthorityStatus")
    $status.children(".table-row").remove()
    $.ajax({
        type: 'GET',
        url: "airlines/" + activeAirline.id + "/competition-authority",
        dataType: 'json',
        success: function(result) {
            $.each(result.statuses || [], function(index, authority) {
                var row = $("<div class='table-row'></div>")
                row.append($("<div class='cell'></div>").text(authority.countryName || authority.countryCode))
                row.append($("<div class='cell'></div>").text(
                    authority.currentSharePercent == null ? "No market data" : Number(authority.currentSharePercent).toFixed(1) + "%"
                ))
                row.append($("<div class='cell'></div>").text(
                    authority.maximumSharePercent == null ? "-" : Number(authority.maximumSharePercent).toFixed(0) + "%"
                ))
                row.append($("<div class='cell'></div>").text(authority.status))
                $status.append(row)
            })
            if (!result.statuses || result.statuses.length === 0) {
                $status.append("<div class='table-row'><div class='cell'>No flight markets to assess yet.</div></div>")
            }
        },
        error: function(jqXHR, textStatus, errorThrown) {
            var row = $("<div class='table-row'><div class='cell'></div></div>")
            row.find(".cell").text(jqXHR.responseJSON && jqXHR.responseJSON.error || jqXHR.responseText || errorThrown)
            $status.append(row)
        }
    })
}

function updateCampaignSummary() {
    $.ajax({
        type: 'GET',
        url: "airlines/" + activeAirline.id + "/campaigns?fullLoad=false",
        contentType: 'application/json; charset=utf-8',
        dataType: 'json',
        success: function(result) {
            var $campaignSummary = $("#officeCanvas .campaignSummary")
            $campaignSummary.children("div.table-row").remove()

            $.each(result, function(index, campaign) {
                var row = $("<div class='table-row'></div>")
                row.append("<div class='cell'>" + getCountryFlagImg(campaign.principalAirport.countryCode) + getAirportText(campaign.principalAirport.city, campaign.principalAirport.iata) + "</div>")
                row.append("<div class='cell'>" + campaign.population + "</div>")

                $campaignSummary.append(row)
            });
            $('#officeTabCampaigns').text(result.length + (result.length == 1 ? " campaign" : " campaigns"))
            if (result.length == 0) {
                $campaignSummary.append("<div class='table-row'><div class='cell'>-</div><div class='cell'>-</div></div>")
            }
        },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
    });
}

function updateAirlineAssets() {
    $.ajax({
        type: 'GET',
        url: "airlines/" + activeAirline.id + "/airport-assets",
        contentType: 'application/json; charset=utf-8',
        dataType: 'json',
        success: function(result) {
            var $assetList = $("#officeCanvas .assetList")
            $assetList.children("div.table-row").remove()

            $.each(result, function(index, asset) {
                var profit = asset.revenue - asset.expense
                var margin
                if (asset.expense == 0) {
                    margin = "-"
                } else {
                    margin = (profit * 100.0 / asset.revenue).toFixed(2)
                }
                var $row = $("<div class='table-row clickable'></div>")
                $row.append("<div class='cell'>" + getCountryFlagImg(asset.airport.countryCode) + asset.airport.iata + "</div>")
                $row.append("<div class='cell'>" + asset.name + "</div>")
                $row.append("<div class='cell' style='text-align: right;'>" + asset.level + "</div>")
                $row.append("<div class='cell' style='text-align: right;'>$" + commaSeparateNumber(profit) + "</div>")
                $row.append("<div class='cell' style='text-align: right;'>" + margin  + "%</div>")

                $row.click(function() {
                    showAssetModal(asset)
                    $("#airportAssetDetailsModal").data('postUpdateFunc', function() {
                        updateAirlineAssets()
                    })
                })
                $assetList.append($row)
            });
            if (result.length == 0) {
                $assetList.append("<div class='table-row'><div class='cell'>-</div><div class='cell'>-</div><div class='cell'>-</div><div class='cell'>-</div><div class='cell'>-</div></div>")
            }
        },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
    });
}



function updateAirlineBases() {
    $('#officeCanvas .table.bases').children('.table-row').remove()

    var airlineId = activeAirline.id
    	var url = "airlines/" + airlineId + "/office-capacity"
        $.ajax({
    		type: 'GET',
    		url: url,
    	    contentType: 'application/json; charset=utf-8',
    	    dataType: 'json',
    	    success: function(officeCapacity) {
    	    	 $(activeAirline.baseAirports).each(function(index, base) {
                    var row = $("<div class='table-row clickable' data-link='airport' onclick='showAirportDetails(" + base.airportId+ ")'></div>")
                    if (base.headquarter) {
                        row.append($("<div class='cell'><img src='assets/images/icons/building-hedge.png' style='vertical-align:middle;'><span>(" + base.scale + ")</span></div><div class='cell'>" + getCountryFlagImg(base.countryCode) + getAirportText(base.city, base.airportCode) + "</div>"))

                    } else {
                        row.append($("<div class='cell'><img src='assets/images/icons/building-low.png' style='vertical-align:middle;'><span>(" + base.scale + ")</span></div><div class='cell'>" + getCountryFlagImg(base.countryCode) + getAirportText(base.city, base.airportCode) + "</div>"))
                    }
                    var capacityInfo = officeCapacity[base.airportId]
                    row.append($("<div class='cell'>" + capacityInfo.staffCapacity + "</div>"))
                    var $capacityDiv
                    if (capacityInfo.staffCapacity < capacityInfo.currentStaffRequired) {
                        $capacityDiv = $("<div class='cell fatal'>" + capacityInfo.currentStaffRequired + "</div>").appendTo(row)
                    } else {
                        $capacityDiv = $("<div class='cell'>" + capacityInfo.currentStaffRequired + "</div>").appendTo(row)
                    }
                    if (capacityInfo.currentStaffRequired != capacityInfo.futureStaffRequired) {
                        $capacityDiv.append("<span>(future : " + capacityInfo.futureStaffRequired + ")</span>")
                    }

                    var $overtimeCompensationDiv
                    if (capacityInfo.currentOvertimeCompensation == 0) {
                        $overtimeCompensationDiv = $("<div class='cell'>-</div>").appendTo(row)
                     } else {
                        $overtimeCompensationDiv = $("<div class='cell'>$" + commaSeparateNumber(capacityInfo.currentOvertimeCompensation) + "</div>").appendTo(row)
                     }

                     if (capacityInfo.currentOvertimeCompensation != capacityInfo.futureOvertimeCompensation) {
                        $overtimeCompensationDiv.append("<span>(future : $" + capacityInfo.futureOvertimeCompensation + ")</span>")
                     }

                    if (base.headquarter) {
                        $('#officeCanvas .table.bases .table-header').after(row)
                    } else {
                       $('#officeCanvas .table.bases').append(row)
                    }
                })
                if (!activeAirline.baseAirports || activeAirline.baseAirports.length == 0) {
                    $('#officeCanvas .table.bases').append("<div class='table-row'><div class='cell'></div></div>")
                }
                populateNavigation($('#officeCanvas .table.bases'))
    	    },
            error: function(jqXHR, textStatus, errorThrown) {
    	            console.log(JSON.stringify(jqXHR));
    	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
    	    }
    	});


}

function updateAirlineColorPicker() {
    var $colorPicker = $('#officeCanvas .airlineColor .picker')
	if (airlineColors[activeAirline.id]) {
		$colorPicker.val(airlineColors[activeAirline.id]);
    } else {
    	$colorPicker.val("#FFFFFF");
	}
}

function updateAirlineDetails() {
	var airlineId = activeAirline.id
	var url = "airlines/" + airlineId + "?extendedInfo=true"
    $.ajax({
		type: 'GET',
		url: url,
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(airline) {
	        $('#officeCanvas .reputationDetails').empty()
	        $('#officeCanvas .reputationDetails').append("<span>" + airline.reputation + " (" + airline.gradeDescription + ")</span>")
            var infoIcon = $('<span><img src="/assets/images/icons/information.png"></span>').appendTo($('#officeCanvas .reputationDetails'))
            var reputationHtml = $("<div></div>")
            if (airline.reputationBreakdowns.breakdowns.length == 0) { //not yet updated by sim on first creation
                reputationHtml.append("<div>Target Reputation: -</div>")
            } else {
                reputationHtml.append("<div>Target Reputation: " + airline.reputationBreakdowns.total.toFixed(2) + "</div>")
            }
            var breakdownList = $("<ul></ul>")
            $.each(airline.reputationBreakdowns.breakdowns, function(index, breakdown) {
                breakdownList.append("<li>" + breakdown.description + " : " + breakdown.value.toFixed(2) + "</li>")
            })
            reputationHtml.append(breakdownList)
            reputationHtml.append("<div class='remarks'>Current reputation adjusts slowly towards the target reputation</div>")
            reputationHtml.append("<div>Next Grade: " + airlineGradeLookup[airline.gradeValue] + "</div>")
            addTooltipHtml(infoIcon, reputationHtml, {'width' : '350px'})

            $('#officeCanvas .airlineName').text(airline.name)
            cancelAirlineRename()
            if (isPremium()) {
                if (airline.renameCooldown) {
                    disableButton($('#officeCanvas .airlineNameDisplaySpan .editButton'), "Cannot rename yet. Cooldown: " + toReadableDuration(airline.renameCooldown))
                } else {
                    enableButton($('#officeCanvas .airlineNameDisplaySpan .editButton'))
                }
            } else {
                disableButton($('#officeCanvas .airlineNameDisplaySpan .editButton'), "Airline rename is only available to Patreon members")
            }

	    	$('#airlineCode').text(airline.airlineCode)
	    	$('#airlineCodeInput').val(airline.airlineCode)
	    	$('#destinations').text(airline.destinations)
	    	$('#fleetSize').text(airline.fleetSize)
	    	$('#fleetAge').text(getYearMonthText(airline.fleetAge))
	    	$('#assets').text('$' + commaSeparateNumber(airline.assets))
	    	$('#officeCanvas .linkCount').text(airline.linkCount)
	    	$('#officeTabRoutes').text(airline.linkCount + (airline.linkCount == 1 ? " route" : " routes"))
	    	$('#officeTabCode').text(airline.airlineCode)
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}


function loadSheets() {
	var airlineId = activeAirline.id
	//reset values
	loadedIncomes = {}
	loadedIncomes['WEEKLY'] = []
	loadedIncomes['MONTHLY'] = []
	loadedIncomes['YEARLY'] = []

	loadedCashFlows = {}
    loadedCashFlows['WEEKLY'] = []
    loadedCashFlows['MONTHLY'] = []
    loadedCashFlows['YEARLY'] = []

	officeSheetPage = 0
	officePeriod = 'WEEKLY'
	$('#officeCanvas select.period').val(officePeriod)

		
	$.ajax({
		type: 'GET',
		url: "airlines/" + airlineId + "/finances",
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(data) {
	    	loadedBalanceSheets = data.balanceSheets
	    	officeCurrentCycle = data.currentCycle
	    	officeTaxRate = Number(data.taxRate)
	    	$("#officeCanvas .taxRateText").text((officeTaxRate * 100).toFixed(2).replace(/\.?0+$/, "") + "%")
	    	var airlineIncomes = data.incomes
	    	//group by period
	    	$.each(airlineIncomes, function(index, airlineIncome) {
	    		loadedIncomes[airlineIncome.period].push(airlineIncome)
	    	})
	    	
	    	var totalPages = loadedIncomes[officePeriod].length
	    	if (totalPages > 0) {
	    		officeSheetPage = totalPages - 1
	    		updateIncomeSheet(loadedIncomes[officePeriod][officeSheetPage])
	    	}
	    	
	    	updateIncomeChart()
	    	var weeklyIncomes = loadedIncomes['WEEKLY']
	    	$("#officeTabIncome").text(weeklyIncomes.length > 0 ? "$" + commaSeparateNumber(weeklyIncomes[weeklyIncomes.length - 1].netIncome) + " last week" : "-")

	    	loadedOperatingStatistics = data.operatingStatistics
	    	updateAirlineMetrics()
	    	
	    	var airlineCashFlows = data.cashFlows
	    	//group by period
	    	$.each(airlineCashFlows, function(index, airlineCashFlow) {
	    		loadedCashFlows[airlineCashFlow.period].push(airlineCashFlow)
	    	})
	    	
	    	totalPages = loadedCashFlows[officePeriod].length
	    	if (totalPages > 0) {
	    		officeSheetPage = totalPages - 1
	    		updateCashFlowSheet(loadedCashFlows[officePeriod][officeSheetPage])
	    	}
	    	
	    	updateCashFlowChart()

	    	if ($('#officeCanvas .sheetOptions .cell.selected').data('type') === 'balance') {
	    		officeSheetPage = loadedBalanceSheets[officePeriod].length - 1
	    		updateBalanceSheet(loadedBalanceSheets[officePeriod][officeSheetPage])
	    	}
	    },
	    error: function(jqXHR, textStatus, errorThrown) {
            console.log(JSON.stringify(jqXHR));
            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}

//charts take their size from the page, so they are only drawn while visible; opening the tab or statement draws them
function updateIncomeChart() {
	var $chart = $("#officeCanvas #totalProfitChart")
	if (loadedIncomes[officePeriod] && $chart.is(":visible")) {
		plotIncomeChart(loadedIncomes[officePeriod], officePeriod, $chart)
	}
}

function updateCashFlowChart() {
	var $chart = $("#officeCanvas #totalCashFlowChart")
	if (loadedCashFlows[officePeriod] && $chart.is(":visible")) {
		plotCashFlowChart(loadedCashFlows[officePeriod], officePeriod, $chart)
	}
}

var ROUTE_HISTORY_WEEKS = 300 //the simulation drops the results of routes after this many weeks
var METRIC_PERIODS = 6

function formatQuantity(value) {
	if (value == null || !isFinite(value)) return "-"
	if (value >= 1e9) return (value / 1e9).toFixed(2) + "B"
	if (value >= 1e6) return (value / 1e6).toFixed(2) + "M"
	return commaSeparateNumber(Math.round(value))
}

function formatFare(value) {
	return value == null || !isFinite(value) ? "-" : "$" + commaSeparateNumber(Math.round(value))
}

var AIRLINE_METRICS = [
	{ group : "Unit revenue" },
	{ key : "rask", label : "RASK", hint : "Operating revenue per available seat kilometer", format : formatUnitAmount },
	{ key : "prask", label : "Passenger RASK", hint : "Ticket revenue per available seat kilometer", format : formatUnitAmount },
	{ key : "yield", label : "Yield", hint : "Ticket revenue per kilometer flown by a passenger", format : formatUnitAmount },
	{ key : "averageFare", label : "Average fare", hint : "Ticket revenue per passenger", format : formatFare },
	{ group : "Unit cost" },
	{ key : "cask", label : "CASK", hint : "Operating cost per available seat kilometer", format : formatUnitAmount },
	{ key : "caskExFuel", label : "CASK excluding fuel", hint : "The part of CASK that does not move with the oil price", format : formatUnitAmount },
	{ key : "caskWithInterest", label : "CASK including interest", hint : "Adds the interest on leases, loans and bonds", format : formatUnitAmount },
	{ key : "spread", label : "RASK less CASK", hint : "Operating profit per available seat kilometer", format : formatUnitAmount },
	{ group : "Traffic" },
	{ key : "passengers", label : "Passengers", hint : "Seats sold", format : formatQuantity },
	{ key : "seatKilometers", label : "ASK", hint : "Available seat kilometers: seats flown times distance", format : formatQuantity },
	{ key : "passengerKilometers", label : "RPK", hint : "Revenue passenger kilometers: seats sold times distance", format : formatQuantity },
	{ key : "loadFactor", label : "Load factor", hint : "RPK as a share of ASK", format : function(value) { return formatPercentage(value, 1) } },
	{ key : "breakEvenLoadFactor", label : "Break-even load factor", hint : "Load factor at which ticket sales would just cover operating costs, at current fares", format : function(value) { return formatPercentage(value, 1) } },
	{ group : "Operations" },
	{ key : "flights", label : "Flights flown", hint : "Without cancelled flights", format : formatQuantity },
	{ key : "averageDistance", label : "Average flight length", hint : "Kilometers per flight", format : function(value) { return value == null ? "-" : commaSeparateNumber(Math.round(value)) + "km" } },
	{ key : "completion", label : "Completion rate", hint : "Share of scheduled flights that were not cancelled", format : function(value) { return formatPercentage(value, 1) } },
	{ key : "onTime", label : "On-time rate", hint : "Share of flown flights without a delay", format : function(value) { return formatPercentage(value, 1) } }
]

//the figures for the weeks an income statement covers, null where they cannot be told
function computeAirlineMetrics(income) {
	var weeks = income.period === "YEARLY" ? 52 : (income.period === "MONTHLY" ? 4 : 1)
	var firstCycle = Math.floor(income.cycle / weeks) * weeks
	var statistics = loadedOperatingStatistics.filter(function(week) { return week.cycle >= firstCycle && week.cycle <= income.cycle })
	var latest = loadedOperatingStatistics[loadedOperatingStatistics.length - 1]
	if (statistics.length === 0 || firstCycle <= latest.cycle - ROUTE_HISTORY_WEEKS) {
		return {}
	}
	var sum = function(property) {
		return statistics.reduce(function(total, week) { return total + week[property] }, 0)
	}
	var ratio = function(numerator, denominator) { return denominator > 0 ? numerator / denominator : null }

	var seatKilometers = sum("seatKilometers")
	var passengerKilometers = sum("passengerKilometers")
	var flights = sum("flights")
	var tickets = income.linksTicketRevenue
	var otherRevenue = income.othersLoungeIncome + income.othersAssetRevenue
	var revenue = tickets + otherRevenue //gains on fuel are deducted from cost instead
	var operatingProfit = income.operatingProfit + Math.max(0, -income.transactionsCreateLink) //opening routes is a one-off
	var cost = revenue - operatingProfit
	var fuelCost = -income.linksFuelCost - income.othersFuelProfit + Math.max(0, -income.transactionsFuelHedgeCost)
	return {
		rask : ratio(revenue, seatKilometers),
		prask : ratio(tickets, seatKilometers),
		"yield" : ratio(tickets, passengerKilometers),
		averageFare : ratio(tickets, sum("passengers")),
		cask : ratio(cost, seatKilometers),
		caskExFuel : ratio(cost - fuelCost, seatKilometers),
		caskWithInterest : ratio(cost + income.interestExpense, seatKilometers),
		spread : ratio(operatingProfit, seatKilometers),
		operatingMargin : ratio(operatingProfit * 100, revenue),
		passengers : sum("passengers"),
		seatKilometers : seatKilometers,
		passengerKilometers : passengerKilometers,
		loadFactor : ratio(passengerKilometers * 100, seatKilometers),
		breakEvenLoadFactor : ratio((cost - otherRevenue) * passengerKilometers * 100, tickets * seatKilometers),
		flights : flights,
		averageDistance : ratio(sum("flightKilometers"), flights),
		completion : ratio(flights * 100, sum("scheduledFlights")),
		onTime : ratio((flights - sum("delayedFlights")) * 100, flights)
	}
}

function updateAirlineMetrics() {
	var weekly = loadedIncomes['WEEKLY'] || []
	var lastWeek = weekly.length > 0 ? computeAirlineMetrics(weekly[weekly.length - 1]) : {}
	$("#officeTabMetrics").text("RASK " + formatUnitAmount(lastWeek.rask) + ", CASK " + formatUnitAmount(lastWeek.cask))

	var period = $("#metricsPeriod").val()
	var weeks = period === "YEARLY" ? 52 : (period === "MONTHLY" ? 4 : 1)
	var periodName = period === "YEARLY" ? "Year" : (period === "MONTHLY" ? "Month" : "Week")
	var incomes = (loadedIncomes[period] || []).slice(-METRIC_PERIODS)
	var metrics = incomes.map(computeAirlineMetrics)

	var $table = $("#airlineMetricsTable")
	$table.children(".table-row").remove()
	var $header = $table.children(".table-header").empty()
	$header.append("<div class='cell'>Metric</div>")
	$.each(incomes, function(index, income) {
		var number = weeks === 1 ? income.cycle : Math.floor(income.cycle / weeks) + 1
		var inProgress = weeks > 1 && (income.cycle + 1) % weeks !== 0
		$header.append($("<div class='cell' align='right'></div>").text(periodName + " " + number + (inProgress ? " (so far)" : "")))
	})
	$.each(AIRLINE_METRICS, function(index, metric) {
		var $row = $("<div class='table-row'></div>").appendTo($table)
		if (metric.group) {
			$row.addClass("metricGroup").append($("<div class='cell'></div>").text(metric.group))
			$.each(incomes, function() { $row.append("<div class='cell'></div>") })
			return
		}
		$("<div class='cell'></div>").text(metric.label).append($("<span class='figureNote'></span>").text(metric.hint)).appendTo($row)
		$.each(metrics, function(index, values) {
			$("<div class='cell' align='right'></div>").text(metric.format(values[metric.key])).toggleClass("negative", values[metric.key] < 0).appendTo($row)
		})
	})

	var current = metrics[metrics.length - 1] || {}
	var previous = metrics[metrics.length - 2] || {}
	var changeText = function(key) {
		if (current[key] == null || !previous[key]) return ""
		var change = (current[key] / previous[key] - 1) * 100
		return (change >= 0 ? "+" : "") + change.toFixed(1) + "% on the " + periodName.toLowerCase() + " before"
	}
	var $summary = $("#metricsSummary")
	$summary.find(".rask").text(formatUnitAmount(current.rask))
	$summary.find(".raskChange").text(changeText("rask"))
	$summary.find(".cask").text(formatUnitAmount(current.cask))
	$summary.find(".caskChange").text(changeText("cask"))
	$summary.find(".spread").text(formatUnitAmount(current.spread)).toggleClass("negative", current.spread < 0)
	$summary.find(".margin").text(formatPercentage(current.operatingMargin, 1) + " operating margin")
	$summary.find(".loadFactor").text(formatPercentage(current.loadFactor, 1))
	$summary.find(".breakEven").text(formatPercentage(current.breakEvenLoadFactor, 1) + " to break even")
}



function officeHistoryStep(step) {
    var type = $('#officeCanvas .sheetOptions').find('.cell.selected').data('type')
    var history = type === 'balance' ? loadedBalanceSheets : (type === 'cashFlow' ? loadedCashFlows : loadedIncomes)
    var totalPages = history[officePeriod].length
    if (officeSheetPage + step < 0) {
        officeSheetPage = 0
    } else if (officeSheetPage + step >= totalPages) {
        officeSheetPage = totalPages - 1
    } else {
        officeSheetPage = officeSheetPage + step
    }

    if (type === 'income') {
        updateIncomeSheet(loadedIncomes[officePeriod][officeSheetPage])
    } else if (type === 'cashFlow') {
    	updateCashFlowSheet(loadedCashFlows[officePeriod][officeSheetPage])
    } else if (type === 'balance') {
        updateBalanceSheet(loadedBalanceSheets[officePeriod][officeSheetPage])
    }
}

function changeOfficePeriod(period, type) {
    var type = $('#officeCanvas .sheetOptions').find('.cell.selected').data('type')
    officePeriod = period
    if (type === 'income') {
        var totalPages = loadedIncomes[officePeriod].length
        officeSheetPage = totalPages - 1
        updateIncomeSheet(loadedIncomes[officePeriod][officeSheetPage])
        updateIncomeChart()
    } else if (type === 'cashFlow') {
        var totalPages = loadedCashFlows[officePeriod].length
    	officeSheetPage = totalPages - 1
    	updateCashFlowSheet(loadedCashFlows[officePeriod][officeSheetPage])
    	updateCashFlowChart()
    } else if (type === 'balance') {
        officeSheetPage = loadedBalanceSheets[officePeriod].length - 1
        updateBalanceSheet(loadedBalanceSheets[officePeriod][officeSheetPage])
    }
}

var displayedIncome

function updateIncomeSheet(airlineIncome) {
	if (airlineIncome) {
		displayedIncome = airlineIncome
		var periodCount
		var inProgress
		if (airlineIncome.period == "WEEKLY") {
			periodCount= airlineIncome.cycle
		} else if (airlineIncome.period == "MONTHLY") {
			periodCount = Math.ceil(airlineIncome.cycle / 4)
			inProgress = (airlineIncome.cycle + 1) % 4
		} else if (airlineIncome.period == "YEARLY") {
			periodCount = Math.ceil(airlineIncome.cycle / 52)
			inProgress = (airlineIncome.cycle + 1) % 52
		}
		
		var cycleText = periodCount + (inProgress ? " (In Progress)" : "")
		
		var ebit = Number(airlineIncome.operatingProfit || 0)
		var capitalGainLoss = Number(airlineIncome.capitalGainLoss || 0)
		var interestExpense = Number(airlineIncome.interestExpense || 0)
		var ebt = Number(airlineIncome.totalProfit || 0)
		var depreciation = -(Number(airlineIncome.linksDepreciation || 0) + Number(airlineIncome.othersDepreciation || 0))
		var ebitda = ebit + depreciation
		var incomeTax = Number(airlineIncome.incomeTax || 0)
		var netIncome = Number(airlineIncome.netIncome || 0)
		var operatingExpense = Number(airlineIncome.totalExpense || 0)

		var leaseInterest = -Number(airlineIncome.leaseInterest || 0)
		var leaseDepreciation = Number(airlineIncome.leaseDepreciation || 0)
		var leaseRent = Number(airlineIncome.leaseRent || 0)
		var beforeIfrs16 = $("#preIfrs16Toggle").is(":checked")
		if (beforeIfrs16) { //the rent is an operating expense again, in place of ROU depreciation and lease interest
			operatingExpense += leaseRent - leaseDepreciation
			ebitda -= leaseRent
			ebit += leaseDepreciation - leaseRent
			interestExpense -= leaseInterest
			ebt += leaseDepreciation + leaseInterest - leaseRent
			netIncome = ebt - incomeTax
		}
		$("#incomeSheet .ifrs16Only").toggle(!beforeIfrs16)
		$("#incomeSheet .preIfrs16Only").toggle(beforeIfrs16)
		$("#leaseRentExpense").text('$' + commaSeparateNumber(-leaseRent))
		$("#leaseDepreciationLine").text('$' + commaSeparateNumber(-leaseDepreciation))
		$("#leaseInterestLine").text('$' + commaSeparateNumber(-leaseInterest))
		$("#othersLeaseInterest").text('$' + commaSeparateNumber(airlineIncome.leaseInterest || 0))
		var effectiveTaxRateText = ebt > 0 ? ((incomeTax / ebt) * 100).toFixed(1) + "%" : "-"

		$("#officeCycleText").text(cycleText)
		$("#totalProfit").text('$' + commaSeparateNumber(ebt))
        $("#totalRevenue").text('$' + commaSeparateNumber(airlineIncome.totalRevenue))
        $("#totalExpense").text('$' + commaSeparateNumber(operatingExpense))
		$("#ebitda").text('$' + commaSeparateNumber(ebitda))
		$("#operatingProfit").text('$' + commaSeparateNumber(ebit))
		$("#capitalGainLoss").text('$' + commaSeparateNumber(capitalGainLoss))
		$("#interestExpense").text('$' + commaSeparateNumber(-interestExpense))
		$("#incomeTax").text('$' + commaSeparateNumber(-incomeTax))
		$("#netIncome").text('$' + commaSeparateNumber(netIncome))
		$("#effectiveTaxRate").text(effectiveTaxRateText)
		$("#lossCarryforward").text('$' + commaSeparateNumber(airlineIncome.lossCarryforward || 0))
        $("#linksProfit").text('$' + commaSeparateNumber(airlineIncome.linksProfit))
        $("#linksRevenue").text('$' + commaSeparateNumber(airlineIncome.linksRevenue))
        $("#linksExpense").text('$' + commaSeparateNumber(airlineIncome.linksExpense))
        $("#linksTicketRevenue").text('$' + commaSeparateNumber(airlineIncome.linksTicketRevenue))
        $("#linksAirportFee").text('$' + commaSeparateNumber(airlineIncome.linksAirportFee))
        $("#linksFuelCost").text('$' + commaSeparateNumber(airlineIncome.linksFuelCost))
        $("#linksCrewCost").text('$' + commaSeparateNumber(airlineIncome.linksCrewCost))
        $("#linksInflightCost").text('$' + commaSeparateNumber(airlineIncome.linksInflightCost))
        $("#linksMaintenance").text('$' + commaSeparateNumber(airlineIncome.linksMaintenanceCost))
        $("#linksLoungeCost").text('$' + commaSeparateNumber(airlineIncome.linksLoungeCost))
        $("#linksDepreciation").text('$' + commaSeparateNumber(airlineIncome.linksDepreciation))
        $("#linksDelayCompensation").text('$' + commaSeparateNumber(airlineIncome.linksDelayCompensation))
        $("#transactionsProfit").text('$' + commaSeparateNumber(airlineIncome.transactionsProfit))
        $("#transactionsRevenue").text('$' + commaSeparateNumber(airlineIncome.transactionsRevenue))
        $("#transactionsExpense").text('$' + commaSeparateNumber(airlineIncome.transactionsExpense))
        $("#transactionsCapitalGain").text('$' + commaSeparateNumber(airlineIncome.transactionsCapitalGain))
        $("#transactionsCreateLink").text('$' + commaSeparateNumber(airlineIncome.transactionsCreateLink))
        $("#transactionsFuelHedgeCost").text('$' + commaSeparateNumber(airlineIncome.transactionsFuelHedgeCost))
        $("#othersProfit").text('$' + commaSeparateNumber(airlineIncome.othersProfit))
        $("#othersRevenue").text('$' + commaSeparateNumber(airlineIncome.othersRevenue))
        $("#othersExpense").text('$' + commaSeparateNumber(airlineIncome.othersExpense))
        $("#othersLoanInterest").text('$' + commaSeparateNumber(airlineIncome.othersLoanInterest))
        $("#othersBaseUpkeep").text('$' + commaSeparateNumber(airlineIncome.othersBaseUpkeep))
        $("#othersOvertimeCompensation").text('$' + commaSeparateNumber(airlineIncome.othersOvertimeCompensation))
        $("#othersLoungeUpkeep").text('$' + commaSeparateNumber(airlineIncome.othersLoungeUpkeep))
        $("#othersLoungeCost").text('$' + commaSeparateNumber(airlineIncome.othersLoungeCost))
        $("#othersLoungeIncome").text('$' + commaSeparateNumber(airlineIncome.othersLoungeIncome))
        $("#othersAssetExpense").text('$' + commaSeparateNumber(airlineIncome.othersAssetExpense))
        $("#othersAssetRevenue").text('$' + commaSeparateNumber(airlineIncome.othersAssetRevenue))
        $("#othersServiceInvestment").text('$' + commaSeparateNumber(airlineIncome.othersServiceInvestment))
        $("#othersAdvertisement").text('$' + commaSeparateNumber(airlineIncome.othersAdvertisement))
        $("#othersFuelProfit").text('$' + commaSeparateNumber(airlineIncome.othersFuelProfit))
        $("#othersDepreciation").text('$' + commaSeparateNumber(airlineIncome.othersDepreciation))
	}
}


function changeCashFlowPeriod(period) {
	officePeriod = period
	var totalPages = loadedCashFlows[officePeriod].length
	officeSheetPage = totalPages - 1
	updateCashFlowSheet(loadedCashFlows[officePeriod][officeSheetPage])
	updateCashFlowChart()
}


function updateCashFlowSheet(airlineCashFlow) {
	if (airlineCashFlow) {
		var periodCount
		var inProgress
		if (airlineCashFlow.period == "WEEKLY") {
			periodCount= airlineCashFlow.cycle
		} else if (airlineCashFlow.period == "MONTHLY") {
			periodCount = Math.ceil(airlineCashFlow.cycle / 4)
			inProgress = (airlineCashFlow.cycle + 1) % 4
		} else if (airlineCashFlow.period == "YEARLY") {
			periodCount = Math.ceil(airlineCashFlow.cycle / 52)
			inProgress = (airlineCashFlow.cycle + 1) % 52
		}
		
		var cycleText = periodCount + (inProgress ? " (In Progress)" : "")
		
		$("#officeCycleText").text(cycleText)
		$("#cashFlowSheet .totalCashFlow").text('$' + commaSeparateNumber(airlineCashFlow.totalCashFlow))
        $("#cashFlowSheet .operation").text('$' + commaSeparateNumber(airlineCashFlow.operatingCashFlow))
        $("#cashFlowSheet .incomeTaxPaid").text('$' + commaSeparateNumber(airlineCashFlow.incomeTax))
        $("#cashFlowSheet .investingCashFlow").text('$' + commaSeparateNumber(airlineCashFlow.investingCashFlow))
        $("#cashFlowSheet .financingCashFlow").text('$' + commaSeparateNumber(airlineCashFlow.financingCashFlow))
        $("#cashFlowSheet .debtFinancingCashFlow").text('$' + commaSeparateNumber(airlineCashFlow.debtFinancingCashFlow))
        $("#cashFlowSheet .loanInterest").text('$' + commaSeparateNumber(airlineCashFlow.loanInterest))
        $("#cashFlowSheet .loanPrincipal").text('$' + commaSeparateNumber(airlineCashFlow.loanPrincipal))
        $("#cashFlowSheet .baseConstruction").text('$' + commaSeparateNumber(airlineCashFlow.baseConstruction))
        $("#cashFlowSheet .buyAirplane").text('$' + commaSeparateNumber(airlineCashFlow.buyAirplane))
        $("#cashFlowSheet .sellAirplane").text('$' + commaSeparateNumber(airlineCashFlow.sellAirplane))
        $("#cashFlowSheet .createLink").text('$' + commaSeparateNumber(airlineCashFlow.createLink))
        $("#cashFlowSheet .facilityConstruction").text('$' + commaSeparateNumber(airlineCashFlow.facilityConstruction))
        $("#cashFlowSheet .oilContract").text('$' + commaSeparateNumber(airlineCashFlow.oilContract))
        $("#cashFlowSheet .assetTransactions").text('$' + commaSeparateNumber(airlineCashFlow.assetTransactions))
        $("#cashFlowSheet .bondFinancing").text('$' + commaSeparateNumber(airlineCashFlow.bondFinancing))
        $("#cashFlowSheet .equityFinancing").text('$' + commaSeparateNumber(airlineCashFlow.equityFinancing))
        $("#cashFlowSheet .loanFinancing").text('$' + commaSeparateNumber(airlineCashFlow.loanFinancing))
        $("#cashFlowSheet .leasePrincipal").text('$' + commaSeparateNumber(airlineCashFlow.leasePrincipal))
        $("#cashFlowSheet .leaseInterest").text('$' + commaSeparateNumber(airlineCashFlow.leaseInterest))
        $("#cashFlowSheet .leaseDeposit").text('$' + commaSeparateNumber(airlineCashFlow.leaseDeposit))
        updateCashFlowBridge(airlineCashFlow)
	}
}

function updateCashFlowBridge(airlineCashFlow) {
	var incomeHistory = loadedIncomes[airlineCashFlow.period] || []
	var matchingIncome = $.grep(incomeHistory, function (airlineIncome) {
		return airlineIncome.cycle === airlineCashFlow.cycle
	})[0]
	var bridge = $("#cashFlowBridge")
	if (!matchingIncome) {
		bridge.find(".ebit, .ebitTaxes, .nopat, .depreciationAddback, .otherOperatingAdjustments, .bridgeOperatingCashFlow, .bridgeTaxPaid, .bridgeLeasePayments, .bridgeInvestingCashFlow, .unleveredFreeCashFlow, .freeCashFlow, .bridgeTaxShield").text("-")
		return
	}

	var taxRate = officeTaxRate
	var ebit = Number(matchingIncome.operatingProfit || 0)
	var capitalGainLoss = Number(matchingIncome.capitalGainLoss || 0)
	var interestExpense = Number(matchingIncome.interestExpense || 0)
	var ebt = Number(matchingIncome.totalProfit || 0)
	var ebitTaxes = Math.round(Math.max(0, ebit) * taxRate)
	var nopat = ebit - ebitTaxes
	var depreciationAddback = -(Number(matchingIncome.linksDepreciation || 0) + Number(matchingIncome.othersDepreciation || 0))
	var taxCashFlow = Number(airlineCashFlow.incomeTax || 0)
	var preTaxOperatingCashFlow = airlineCashFlow.operatingCashFlow - taxCashFlow
	var otherOperatingAdjustments = preTaxOperatingCashFlow - ebit - depreciationAddback
	var leasePayments = Number(airlineCashFlow.leaseCashFlow || 0) //negative when paid
	var cashFreeCashFlow = airlineCashFlow.operatingCashFlow + airlineCashFlow.investingCashFlow + leasePayments
	var unleveredFreeCashFlow = preTaxOperatingCashFlow + airlineCashFlow.investingCashFlow + leasePayments - ebitTaxes
	var preInterestTax = Math.round(Math.max(0, ebit + capitalGainLoss) * taxRate)
	var leveredTax = Math.round(Math.max(0, ebt) * taxRate)
	var taxShield = Math.max(0, preInterestTax - leveredTax)
	var shieldLabel
	if (interestExpense <= 0) {
		shieldLabel = "$0 (no interest)"
	} else if (ebt > 0 && Number(matchingIncome.incomeTax || 0) === 0) {
		shieldLabel = "$0 (profit sheltered by losses)"
	} else if (taxShield <= 0) {
		shieldLabel = "$0 (loss period)"
	} else if (ebt < 0) {
		shieldLabel = "$" + commaSeparateNumber(taxShield) + " (partial)"
	} else {
		shieldLabel = "$" + commaSeparateNumber(taxShield) + " (full)"
	}

	bridge.find(".ebit").text('$' + commaSeparateNumber(ebit))
	bridge.find(".ebitTaxes").text('$' + commaSeparateNumber(-ebitTaxes))
	bridge.find(".nopat").text('$' + commaSeparateNumber(nopat))
	bridge.find(".depreciationAddback").text('$' + commaSeparateNumber(depreciationAddback))
	bridge.find(".otherOperatingAdjustments").text('$' + commaSeparateNumber(otherOperatingAdjustments))
	bridge.find(".bridgeOperatingCashFlow").text('$' + commaSeparateNumber(preTaxOperatingCashFlow))
	bridge.find(".bridgeTaxPaid").text('$' + commaSeparateNumber(taxCashFlow))
	bridge.find(".bridgeInvestingCashFlow").text('$' + commaSeparateNumber(airlineCashFlow.investingCashFlow))
	bridge.find(".bridgeLeasePayments").text('$' + commaSeparateNumber(leasePayments))
	bridge.find(".unleveredFreeCashFlow").text('$' + commaSeparateNumber(unleveredFreeCashFlow))
	bridge.find(".freeCashFlow").text('$' + commaSeparateNumber(cashFreeCashFlow))
	bridge.find(".bridgeTaxShield").text(shieldLabel)
}

function setTargetServiceQuality(targetServiceQuality) {
	var airlineId = activeAirline.id
	var url = "airlines/" + airlineId + "/target-service-quality"
	if (!checkTargetServiceQualityInput(targetServiceQuality)) { //if invalid, then return
	    return;
	}

    var data = { "targetServiceQuality" : parseInt(targetServiceQuality) }
	$.ajax({
		type: 'PUT',
		url: url,
	    data: JSON.stringify(data),
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(result) {
	    	activeAirline.targetServiceQuality = result.targetServiceQuality
	    	updateServiceFundingDetails()
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}

function checkTargetServiceQualityInput(input) {
    var value = parseInt(input)
    if (value === undefined) {
        $("#serviceFundingInputSpan .warning").show()
        return false;
    } else {
        if (input < 0 || input > 100) {
            $("#serviceFundingInputSpan .warning").show()
            return false;
        } else { //ok
            $("#serviceFundingInputSpan .warning").hide()
            return true;
        }
    }
}

function setAirplaneRenewal(threshold) {
	var airlineId = activeAirline.id
	var url = "airlines/" + airlineId + "/airplane-renewal"
	var data
	if (threshold) {
		data = { "threshold" : parseInt(threshold) }
	} else {
		data = { "threshold" : -1 } //disable
	} 
		
	
		
	$.ajax({
		type: 'PUT',
		url: url,
	    data: JSON.stringify(data),
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(result) {
	    	updateAirplaneRenewalDetails()
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}

function editAirlineCode() {
	$('#airlineCodeDisplaySpan').hide()
	$('#airlineCodeInputSpan').show()
}

function validateAirlineCode(airlineCode) {
	if (/[^a-zA-Z]/.test(airlineCode) || airlineCode.length != 2) {
		$('#airlineCodeInputSpan .warning').show()
	} else {
		$('#airlineCodeInputSpan .warning').hide()
	}
}

function setAirlineCode(airlineCode) {
	var airlineId = activeAirline.id
	var url = "airlines/" + airlineId + "/airline-code"
    var data = { "airlineCode" : airlineCode }
	$.ajax({
		type: 'PUT',
		url: url,
	    data: JSON.stringify(data),
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(airline) {
	    	activeAirline.airlineCode = airline.airlineCode
	    	$('#airlineCode, #officeTabCode').text(airline.airlineCode)
	    	$('#airlineCodeInputSpan').hide()
	    	$('#airlineCodeDisplaySpan').show()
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


function editAirlineName() {
	$('#officeCanvas .airlineNameDisplaySpan').hide()
	$('#officeCanvas .airlineNameInput').val(activeAirline.name)
	validateAirlineName(activeAirline.name)
	$('#officeCanvas .airlineNameInputSpan').show()
}

function validateAirlineName(airlineName) {
    $.ajax({
        type: 'GET',
        url: "signup/airline-name-check?airlineName=" + airlineName,
        contentType: 'application/json; charset=utf-8',
        dataType: 'json',
        success: function(result) {
            if (result.ok) {
                enableButton('#officeCanvas .airlineNameInputSpan .confirm')
                $('#officeCanvas .airlineNameInputSpan .warning').hide()
            } else {
                disableButton('#officeCanvas .airlineNameInputSpan .confirm')
                $('#officeCanvas .airlineNameInputSpan .warning').text(result.rejection)
                $('#officeCanvas .airlineNameInputSpan .warning').show()
            }
        },
        error: function(jqXHR, textStatus, errorThrown) {
                console.log(JSON.stringify(jqXHR));
                console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
        }
    })
}

function confirmAirlineRename(airlineName) {
    promptConfirm("Change airline name to " + airlineName + " ? Can only rename every 30 days.", function() {
        var airlineId = activeAirline.id
        	var url = "airlines/" + airlineId + "/airline-name"
            var data = { "airlineName" : airlineName }
        	$.ajax({
        		type: 'PUT',
        		url: url,
        	    data: JSON.stringify(data),
        	    contentType: 'application/json; charset=utf-8',
        	    dataType: 'json',
        	    success: function(airline) {
        	    	loadUser(false)
        	    	showOfficeCanvas()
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
    })
}

function cancelAirlineRename() {
    $('#officeCanvas .airlineNameDisplaySpan').show()
	$('#officeCanvas .airlineNameInputSpan').hide()
}





function loadLogoTemplates() {
	$('#logoTemplates').empty()
	$.ajax({
		type: 'GET',
		url: "logos/templates",
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(templates) {
	    	//group by period
	    	$.each(templates, function(index, templateIndex) {
	    		$('#logoTemplates').append('<div style="padding: 3px; margin: 3px; float: left;" class="clickable" onclick="selectLogoTemplate(' + templateIndex + ')"><img src="logos/templates/' + templateIndex + '"></div>')
	    	})
	    	
	    	
	    },
	    error: function(jqXHR, textStatus, errorThrown) {
            console.log(JSON.stringify(jqXHR));
            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}

function editAirlineLogo() {
	var modal = $('#logoModal')
	$('#logoTemplateIndex').val(0)
	generateLogoPreview()
	modal.fadeIn(200)
}

function selectLogoTemplate(templateIndex) {
	$('#logoTemplateIndex').val(templateIndex)
	generateLogoPreview()
}

function generateLogoPreview() {
	var logoTemplate = $('#logoTemplateIndex').val()

	var color1 = $('#logoModal .picker.color1').val()
    var color2 = $('#logoModal .picker.color2').val()

	var url = "logos/preview?templateIndex=" + logoTemplate + "&color1=" + encodeURIComponent(color1) + "&color2=" + encodeURIComponent(color2)
	$('#logoPreview').empty();
	$('#logoPreview').append('<img src="' + url + '">')
}

function setAirlineLogo() {
	var logoTemplate = $('#logoTemplateIndex').val() 
	var color1 = $('#logoModal .picker.color1').val()
    var color2 = $('#logoModal .picker.color2').val()
	
	var url = "airlines/" + activeAirline.id + "/set-logo?templateIndex=" + logoTemplate + "&color1=" + encodeURIComponent(color1) + "&color2=" + encodeURIComponent(color2)
    $.ajax({
		type: 'GET',
		url: url,
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(dummy) {
	    	updateAirlineLogo()
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}

function setAirlineColor(color) {
	var url = "airlines/" + activeAirline.id + "/set-color?color=" + encodeURIComponent(color)
    $.ajax({
		type: 'GET',
		url: url,
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(dummy) {
	    	updateAirlineColors()
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}

function showUploadLogo() {
	if (activeAirline.reputation >= 40) {
		updateLogoUpload()
		$('#uploadLogoModal .uploadForbidden').hide()
		$('#uploadLogoModal .uploadPanel').show()
	} else {
		$('#uploadLogoModal .uploadForbidden .warning').text('You may only upload airline banner at Reputation 40 or above')
		$('#uploadLogoModal .uploadForbidden').show()
		$('#uploadLogoModal .uploadPanel').hide()
	}
	
	$('#uploadLogoModal').fadeIn(200)
}


function updateLogoUpload() {
	$('#uploadLogoModal .uploadPanel .warning').hide()
	if (logoUploaderObj) {
		logoUploaderObj.reset()
	}
	
	logoUploaderObj = $("#uploadLogoModal .uploadPanel .fileuploader").uploadFile({
		url:"airlines/" + activeAirline.id + "/logo",
		multiple:false,
		dragDrop:false,
		acceptFiles:"image/png",
		fileName:"logoFile",
		maxFileSize:100*1024,
		onSuccess:function(files,data,xhr,pd)
		{
			if (data.success) {
				$('#uploadLogoModal .uploadPanel .warning').hide()
				closeModal($('#uploadLogoModal'))
				updateAirlineLogo()
			} else if (data.error) {
				$('#uploadLogoModal .uploadPanel .warning').text(data.error)
				$('#uploadLogoModal .uploadPanel .warning').show()
			}
			
		}
	});
}

function updateLiveryInfo() {
    $('#officeCanvas img.livery').attr('src', 'airlines/' + activeAirline.id + "/livery?dummy=" + Math.random())
}

function showUploadLivery() {
	if (activeAirline.reputation >= 40) {
		updateLiveryUpload()
		$('#uploadLiveryModal .uploadForbidden').hide()
		$('#uploadLiveryModal .uploadPanel').show()
	} else {
		$('#uploadLiveryModal .uploadForbidden .warning').text('You may only upload airline livery at Reputation 40 or above')
		$('#uploadLiveryModal .uploadForbidden').show()
		$('#uploadLiveryModal .uploadPanel').hide()
	}

	$('#uploadLiveryModal').fadeIn(200)
}


function updateLiveryUpload() {
	$('#uploadLiveryModal .uploadPanel .warning').hide()
	if (liveryUploaderObj) {
		liveryUploaderObj.reset()
	}

	liveryUploaderObj = $("#uploadLiveryModal .uploadPanel .fileuploader").uploadFile({
		url:"airlines/" + activeAirline.id + "/livery",
		multiple:false,
		dragDrop:false,
		acceptFiles:"image/png",
		fileName:"liveryFile",
		maxFileSize:1 * 1024 * 1024,
		onSuccess:function(files,data,xhr,pd)
		{
			if (data.success) {
				$('#uploadLiveryModal .uploadPanel .warning').hide()
				closeModal($('#uploadLiveryModal'))
				updateLiveryInfo()
			} else if (data.error) {
				$('#uploadLiveryModal .uploadPanel .warning').text(data.error)
				$('#uploadLiveryModal .uploadPanel .warning').show()
			}

		}
	});
}

function deleteLivery() {
    var url = "airlines/" + activeAirline.id + "/livery"
    $.ajax({
		type: 'DELETE',
		url: url,
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(dummy) {
	    	updateLiveryInfo()
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}

function saveSlogan() {
    var url = "airlines/" + activeAirline.id + "/slogan"
    $.ajax({
		type: 'PUT',
		url: url,
		contentType: 'application/json; charset=utf-8',
        dataType: 'json',
	    data: JSON.stringify({ 'slogan' : $('#officeCanvas .slogan').val() }) ,


	    success: function(result) {
	    	$('#officeCanvas .slogan').val(result.slogan)
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}

function loadSlogan(callback) {
    var url = "airlines/" + activeAirline.id + "/slogan"
    $.ajax({
		type: 'GET',
		url: url,
	    dataType: 'json',
	    success: function(result) {
	    	callback(result.slogan)
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}




function editTargetServiceQuality() {
	$('#serviceFundingDisplaySpan').hide()
	$('#serviceFundingInputSpan').show()
}


function updateServiceFundingDetails() {
	$('#currentServiceQuality').text(activeAirline.serviceQuality)
	
	$('#targetServiceQuality').text(activeAirline.targetServiceQuality)
	$('#targetServiceQualityInput').val(activeAirline.targetServiceQuality)
	
	$('#serviceFundingDisplaySpan').show()
	$('#serviceFundingInputSpan').hide()

	$('#fundingProjection').text('...')
	$.ajax({
		type: 'GET',
		url: "airlines/" + activeAirline.id + "/service-funding-projection",
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(result) {
	    	$('#fundingProjection').text(commaSeparateNumber(result.fundingProjection))
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
	
}

function editAirplaneRenewal() {
	$('#airplaneRenewalDisplaySpan').hide()
	$('#airplaneRenewalInputSpan').show()
}


function updateAirplaneRenewalDetails() {
	$.ajax({
		type: 'GET',
		url: "airlines/" + activeAirline.id + "/airplane-renewal",
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(airplaneRenewal) {
	    	if (airplaneRenewal.threshold) {
	    		$('#airplaneRenewal').text('Below ' + airplaneRenewal.threshold + "%")
	    		$('#airplaneRenewalInput').val(airplaneRenewal.threshold)
	    	} else {
	    		$('#airplaneRenewal').text('-')
	    		$('#airplaneRenewalInput').val(40)
	    	}
	    	$('#airplaneRenewalDisplaySpan').show()
	    	$('#airplaneRenewalInputSpan').hide()
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}


function updateChampionedCountriesDetails() {
	$('#championedCountriesList').children('div.table-row').remove()

    	$.ajax({
    		type: 'GET',
    		url: "airlines/" + activeAirline.id + "/championed-countries",
    	    contentType: 'application/json; charset=utf-8',
    	    dataType: 'json',
    	    success: function(championedCountries) {
    	    	$(championedCountries).each(function(index, championDetails) {
    	    		var country = championDetails.country
    	    		var row = $("<div class='table-row clickable' data-link='country' onclick=\"showCountryView('" + country.countryCode + "');\"></div>")
    	    		row.append("<div class='cell'>" + getRankingImg(championDetails.ranking) + "</div>")
    	    		row.append("<div class='cell'>" + getCountryFlagImg(country.countryCode) + country.name + "</div>")
    	    		$('#championedCountriesList').append(row)
    	    	})

    	    	populateNavigation($('#championedCountriesList'))

    	    	if ($(championedCountries).length == 0) {
    	    		var row = $("<div class='table-row'></div>")
    	    		row.append("<div class='cell'>-</div>")
    	    		row.append("<div class='cell'>-</div>")
    	    		$('#championedCountriesList').append(row)
    	    	}
    	    },
            error: function(jqXHR, textStatus, errorThrown) {
    	            console.log(JSON.stringify(jqXHR));
    	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
    	    }
    	});

}

function updateChampionedAirportsDetails() {
	$('#championedAirportsList').children('div.table-row').remove()
	
	$.ajax({
		type: 'GET',
		url: "airlines/" + activeAirline.id + "/championed-airports",
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(championedInfo) {
	        $(championedInfo.airports).each(function(index, championDetails) {
	    		var row = $("<div class='table-row clickable' data-link='airport' onclick=\"showAirportDetails('" + championDetails.airportId + "');\"></div>")
	    		row.append("<div class='cell'>" + getRankingImg(championDetails.ranking) + "</div>")
	    		row.append("<div class='cell'>" + getCountryFlagImg(championDetails.countryCode) + championDetails.airportText + "</div>")
	    		row.append("<div class='cell' style='text-align: right;'>" + commaSeparateNumber(championDetails.loyalistCount) + "</div>")
	    		if (index < championedInfo.maxEntries) {
                    row.append("<div class='cell' style='text-align: right;'>" + championDetails.reputationBoost + "</div>")
                } else {
                    var $cell = $("<div class='cell' style='text-align: right; color:#888888;'><img src='assets/images/icons/exclamation-circle.png' style='vertical-align: middle;'/>" + championDetails.reputationBoost + "</div>")
                    row.attr("title", "Entry gives no boost beyond top " + championedInfo.maxEntries)
                    row.append($cell)
                }

	    		$('#championedAirportsList').append(row)

	    	})

	    	populateNavigation($('#championedAirportsList'))
	    	
            if (championedInfo.airports.length == 0) {
	    		var row = $("<div class='table-row'></div>")
	    		row.append("<div class='cell'>-</div>")
	    		row.append("<div class='cell'>-</div>")
	    		row.append("<div class='cell'>-</div>")
	    		row.append("<div class='cell'>-</div>")
	    		$('#championedAirportsList').append(row)
	    	}
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
	
}


function selectSheet(tab, sheet) {
    tab.siblings().removeClass("selected")
	tab.addClass("selected")
	sheet.siblings(".sheet").hide()
	sheet.show()

    var type = tab.data('type')
    //each statement has its own history length, so open on its latest page
    var history = type === 'balance' ? loadedBalanceSheets : (type === 'cashFlow' ? loadedCashFlows : loadedIncomes)
    officeSheetPage = history[officePeriod].length - 1
    if (type === 'income') {
        updateIncomeSheet(loadedIncomes[officePeriod][officeSheetPage])
        updateIncomeChart()
    } else if (type === 'cashFlow') {
        updateCashFlowSheet(loadedCashFlows[officePeriod][officeSheetPage])
    	updateCashFlowChart()
    } else if (type === 'balance') {
        officeSheetPage = loadedBalanceSheets[officePeriod].length - 1
        updateBalanceSheet(loadedBalanceSheets[officePeriod][officeSheetPage])
    }
}

function updateBalanceSheet(balanceSheet) {
	if (!balanceSheet) {
		return
	}
	var cycle = balanceSheet.cycle
	var periodText = officePeriod === 'MONTHLY' ? Math.ceil(cycle / 4) : (officePeriod === 'YEARLY' ? Math.ceil(cycle / 52) : cycle)
	$("#officeCycleText").text(periodText + (cycle === officeCurrentCycle ? " (Now)" : ""))
	$.each(balanceSheet, function(name, amount) {
		$("#balanceSheet ." + name).text('$' + commaSeparateNumber(amount))
	})
	var ratio = function(numerator, denominator, suffix) {
		return denominator > 0 ? (numerator / denominator).toFixed(2) + suffix : "-"
	}
	$("#balanceSheet .debtToEquity").text(ratio(balanceSheet.totalDebt, balanceSheet.totalEquity, "x"))
	$("#balanceSheet .currentRatio").text(ratio(balanceSheet.currentAssets, balanceSheet.currentLiabilities, "x"))
	$("#balanceSheet .equityRatio").text(balanceSheet.totalAssets > 0 ? (balanceSheet.totalEquity / balanceSheet.totalAssets * 100).toFixed(1) + "%" : "-")
}



function setMaintenanceLevel(maintenanceLevel) {
	var airlineId = activeAirline.id
	var url = "airlines/" + airlineId + "/maintenanceQuality"
    var data = { "maintenanceQuality" : parseInt(maintenanceLevel) }
	$.ajax({
		type: 'PUT',
		url: url,
	    data: JSON.stringify(data),
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function() {
	    	activeAirline.maintenanceQuality = maintenanceLevel
	    	updateMaintenanceLevelDetails()
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}

function editMaintenanceLevel() {
	$('#maintenanceLevelDisplaySpan').hide()
	$('#maintenanceLevelInputSpan').show()
}

function updateMaintenanceLevelDetails() {
	$('#maintenanceLevel').text(activeAirline.maintenanceQuality + "%")
	$('#maintenanceLevelInput').val(activeAirline.maintenanceQuality)
	$("#maintenanceLevelGauge").empty()
	$('#maintenanceLevelDisplaySpan').show()
	$('#maintenanceLevelInputSpan').hide()
	plotMaintenanceLevelGauge($("#maintenanceLevelGauge"), $("#maintenanceLevelInput"), function(newLevel) {
		setMaintenanceLevel(newLevel)
	})
}


function updateResetAirlineInfo() {
	var airlineId = activeAirline.id
	var url = "airlines/" + airlineId + "/reset-consideration"
    $.ajax({
		type: 'GET',
		url: url,
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',
	    success: function(result) {
	    	if (result.rebuildRejection) {
	    		disableButton($("#officeCanvas .button.resetAirline.rebuild"), result.rebuildRejection)
	    	} else {
	    	    enableButton($("#officeCanvas .button.resetAirline.rebuild"))
	    	}

            if (result.bankruptRejection) {
                disableButton($("#officeCanvas .button.resetAirline.bankrupt"), result.bankruptRejection)
            } else {
                enableButton($("#officeCanvas .button.resetAirline.bankrupt"))
            }


	    	if (result.overall >= 0) {
	    		$("#officeCanvas #resetBalance").text(commaSeparateNumber(result.overall))
	    	} else {
	    		$("#officeCanvas #resetBalance").text('-' + commaSeparateNumber(result.overall * -1)) //to avoid the () negative number which could be confusing
	    	}
	    	
	    	$('.resetTooltip .airplanes').text(commaSeparateNumber(result.airplanes))
	    	$('.resetTooltip .bases').text(commaSeparateNumber(result.bases))
	    	$('.resetTooltip .assets').text(commaSeparateNumber(result.assets))
	    	$('.resetTooltip .loans').text(commaSeparateNumber(result.loans))
	    	$('.resetTooltip .bonds').text(commaSeparateNumber(result.bonds))
	    	$('.resetTooltip .shareholders').text(commaSeparateNumber(result.shareholders))
	    	$('.resetTooltip .oilContracts').text(commaSeparateNumber(result.oilContracts))
	    	$('.resetTooltip .leases').text(commaSeparateNumber(result.leases))
	    	$('.resetTooltip .cash').text(commaSeparateNumber(result.existingBalance))
	    	$('.resetTooltip .overall').text(commaSeparateNumber(result.overall))
	    	
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}

function resetAirline(keepAssets) {
	$.ajax({
		type: 'POST', //POST so a cross-site link cannot trigger it (session cookie is SameSite=Lax)
		url: "airlines/" + activeAirline.id + "/reset?keepAssets=" + keepAssets,
	    dataType: 'json',
	    success: function() {
	    	updateAllPanels(activeAirline.id)
	    	selectedLink = undefined
	    	showWorldMap()
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
	
}

function populateBaseDetailsModal() {
	$.ajax({
		type: 'GET',
		url: "airports/base/scale-details",
	    contentType: 'application/json; charset=utf-8',
	    dataType: 'json',

	    success: function(result) {
	        var $table = $('#baseDetailsModal .scaleDetails')
            var $remarks = $('#baseDetailsModal .groupRemarks')
            $remarks.empty()
            var index = 1
	        $.each(result.groupInfo, function(group, description) {
//                var $header = $table.find('.table-header .cell[data-group="' + group + '"]')
//                addTooltip($header, description, {'width' : '200px'})
                $remarks.append("<h5><span class='dot'>Freq Cap " + (index ++) +  " - " + description + "</span></h5>")
            })

	        $table.children("div.table-row").remove()
	    	$.each(result.scaleProgression, function(index, entry) {
	    	    var maxFrequency = entry.maxFrequency

                var row = $("<div class='table-row'></div>")
                row.append("<div class='cell'>" + entry.scale + "</div>")

                row.append("<div class='cell'>" + entry.headquartersStaffCapacity + "/" + entry.baseStaffCapacity + "</div>")
                row.append("<div class='cell'>" + maxFrequency.GROUP_1 + "</div>")
                row.append("<div class='cell'>" + maxFrequency.GROUP_2 + "</div>")
                row.append("<div class='cell'>" + maxFrequency.GROUP_3 + "</div>")
                row.attr('data-scale', entry.scale)

                $table.append(row)
	    	})
	    },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
	});
}

function showBaseDetailsModal() {
    var scale = $('#baseDetailsModal').data('scale')
    $('#baseDetailsModal .table-row').removeClass('selected')

    if (scale) {
        var $selectRow = $('#baseDetailsModal').find('.table-row[data-scale="' + scale + '"]')
        $selectRow.addClass('selected')
    }

    $('#baseDetailsModal').fadeIn(500)

}