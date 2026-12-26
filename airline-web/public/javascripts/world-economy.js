var worldEconomy
var bulletinWeeks //how many weeks with news are shown
var BULLETIN_PAGE = 12

var NEWS_CATEGORIES = {
	"ECONOMY": { label: "Economy", icon: "chart-up.png" },
	"OIL": { label: "Oil", icon: "oil-barrel.png" },
	"AIRLINES": { label: "Airlines", icon: "airplane.png" },
	"WORLD": { label: "And finally", icon: "globe-green.png" }
}

function showWorldEconomyCanvas() {
	setActiveDiv($("#worldEconomyCanvas"))
	highlightTab($('.worldEconomyCanvasTab'))
	bulletinWeeks = BULLETIN_PAGE
	loadWorldEconomy()
}

function loadWorldEconomy() {
	$.ajax({
		type: 'GET',
		url: "world-economy",
		contentType: 'application/json; charset=utf-8',
		dataType: 'json',
		success: function(result) {
			worldEconomy = result
			showWorldEconomyState()
			showBulletin()
			plotWorldEconomyCharts()
			markNewsAsRead(result.news)
		},
		error: function(jqXHR, textStatus, errorThrown) {
			console.log(JSON.stringify(jqXHR));
			console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
		}
	})
}

function toChangeText(percentage) {
	var rounded = Math.round(percentage)
	return rounded == 0 ? "Normal" : (rounded > 0 ? "+" : "−") + Math.abs(rounded) + "%"
}

function showWorldEconomyState() {
	var $state = $("#worldEconomyCanvas .economyState")
	$state.find('.phase').text(worldEconomy.phase)
	$state.find('.phaseDescription').text(worldEconomy.description)
	$state.find('.phaseWarning').toggle(worldEconomy.isWeak)
	$state.find('.shock').toggle(!!worldEconomy.shock)
	if (worldEconomy.shock) {
		$state.find('.shockLabel').text(worldEconomy.shock.label)
		$state.find('.shockDescription').text(worldEconomy.shock.description + " It began " + (worldEconomy.shock.weeks <= 1 ? "this week." : (worldEconomy.shock.weeks - 1) + " week(s) ago."))
	}

	var current = worldEconomy.current
	var latest = worldEconomy.history[worldEconomy.history.length - 1] || {}
	var $effects = $state.find('.effects').empty()
	var addEffect = function(label, value, note) {
		var $row = $("<div class='table-row'></div>").appendTo($effects)
		$("<div class='label'></div>").append($("<h5></h5>").text(label + ":")).appendTo($row)
		var $value = $("<div class='value'></div>").text(value).appendTo($row)
		if (note) $("<span class='note'></span>").text(note).appendTo($value)
	}
	addEffect("Business travelers", toChangeText(current.business))
	addEffect("Tourists", toChangeText(current.tourist))
	addEffect("Earned per ticket", (100 + Math.round(current.fares)) + "%", "of your ticket price")
	if (latest.oilPrice) addEffect("Oil price", "$" + latest.oilPrice.toFixed(2), "a barrel, normally about $" + worldEconomy.normalOilPrice)
	if (latest.interestRate) addEffect("Interest rate (SOFR)", (latest.interestRate * 100).toFixed(2) + "%", "before the margin for your credit rating")
	if (worldEconomy.creditStress > 0) addEffect("Extra margin on new debt", "+" + (worldEconomy.creditStress * 100).toFixed(2) + "%", "as lenders are nervous")

	$state.find('.advice').text(getEconomyAdvice(current))
}

function getEconomyAdvice(current) {
	var fareChange = Math.round(current.fares)
	if (fareChange < 0) {
		return "More tickets are sold at a discount now, so you earn " + Math.abs(fareChange) + "% less per ticket than the price you set. This recovers with the economy, so there is no need to change your prices."
	} else if (fareChange > 0) {
		return "Discounts are rare now, so you earn " + fareChange + "% more per ticket than the price you set. This changes with the economy, so there is no need to change your prices."
	} else {
		return "The economy is close to normal, so you earn the full price you set for your tickets. In bad times you will earn a few percent less per ticket, and in a boom a few percent more."
	}
}

function toBulletinDate(cycle) {
	var weeksAgo = worldEconomy.cycle - cycle
	if (weeksAgo == 0) return "This week"
	if (weeksAgo == 1) return "Last week"
	return weeksAgo + " weeks ago"
}

function showBulletin() {
	var $bulletin = $("#worldEconomyCanvas .bulletin").empty()
	var cycles = []
	$.each(worldEconomy.news, function(index, news) {
		if (cycles[cycles.length - 1] != news.cycle) cycles.push(news.cycle)
	})
	if (cycles.length == 0) {
		$("<p></p>").text("The first bulletin comes out next week.").appendTo($bulletin)
	}
	$.each(cycles.slice(0, bulletinWeeks), function(index, cycle) {
		var $week = $("<div class='bulletinWeek'></div>").appendTo($bulletin)
		$("<h5></h5>").text(toBulletinDate(cycle)).attr("title", "Week " + cycle).appendTo($week)
		$.each(worldEconomy.news, function(index, news) {
			if (news.cycle != cycle) return
			var category = NEWS_CATEGORIES[news.category]
			var $news = $("<div class='news'></div>").toggleClass("important", news.category != "WORLD" && !!news.detail).appendTo($week)
			$("<img>").attr({ src: "assets/images/icons/" + category.icon, title: category.label, alt: category.label }).appendTo($news)
			var $text = $("<div></div>").appendTo($news)
			$("<div class='headline'></div>").text(news.headline).appendTo($text)
			if (news.detail) $("<div class='detail'></div>").text(news.detail).appendTo($text)
			if (news.airlineId && news.airlineName) {
				$("<a href='javascript:void(0)' class='detail'></a>").text("About " + news.airlineName).on('click', function() { showRivalsCanvas(news.airlineId) }).appendTo($text)
			}
		})
	})
	$("#worldEconomyCanvas .olderNews").toggle(cycles.length > bulletinWeeks)
}

function showOlderNews() {
	bulletinWeeks += BULLETIN_PAGE
	showBulletin()
}

function plotWorldEconomyCharts() {
	var history = worldEconomy.history
	var toIndex = function(property) { return function(week) { return Math.round((100 + week[property]) * 10) / 10 } }
	plotWeeklyChart($("#economyIndexChart"), history, [{ name: "World economy", getValue: function(week) { return week.index } }], { normal: 100, min: 90, max: 110 })
	plotWeeklyChart($("#travelDemandChart"), history, [
		{ name: "Business travelers", getValue: toIndex("business") },
		{ name: "Tourists", getValue: toIndex("tourist") },
		{ name: "Earned per ticket", getValue: toIndex("fares") }
	], { normal: 100, min: 90, max: 110 })
	plotWeeklyChart($("#economyOilChart"), history, [{ name: "Oil price", getValue: function(week) { return week.oilPrice } }], { normal: worldEconomy.normalOilPrice, min: 70, max: 100, prefix: "$" })
	plotWeeklyChart($("#economyRateChart"), history, [{ name: "Interest rate", getValue: function(week) { return week.interestRate == null ? null : Math.round(week.interestRate * 10000) / 100 } }], { normal: 4.5, min: 3, max: 6, suffix: "%" })
}

//colors that can be told apart with color blindness, on light and dark backgrounds
var ECONOMY_CHART_COLORS = { light: "257de0,f47230,00b894", dark: "338ced,e76624,00a888" }

//options.min and options.max: the smallest range that is shown, so that a quiet period does not look dramatic
function plotWeeklyChart($container, weeks, series, options) {
	$container.children(':FusionCharts').each(function() {
		$(this)[0].dispose()
	})
	var prefix = options.prefix || ""
	var suffix = options.suffix || ""
	var min = options.min
	var max = options.max
	var datasets = $.map(series, function(line) {
		return { seriesname: line.name, data: $.map(weeks, function(week) {
			var value = line.getValue(week)
			if (value == null) return {}
			min = Math.min(min, value)
			max = Math.max(max, value)
			return { value: value, toolText: "Week " + week.cycle + " (" + week.phase.toLowerCase() + "){br}" + line.name + ": " + prefix + value + suffix }
		}) }
	})
	var chartConfig = {
		"numberPrefix": prefix,
		"numberSuffix": suffix,
		"animation": "0",
		"showBorder": "0",
		"showValues": "0",
		"showLegend": series.length > 1 ? "1" : "0",
		"legendShadow": "0",
		"legendBorderAlpha": "0",
		"lineThickness": "2",
		"drawAnchors": weeks.length > 1 ? "0" : "1",
		"bgAlpha": "0",
		"canvasBorderAlpha": "0",
		"showAlternateHGridColor": "0",
		"divLineAlpha": "30",
		"drawCrossLine": "1",
		"yAxisMinValue": Math.floor(min),
		"yAxisMaxValue": Math.ceil(max),
		"labelStep": Math.max(1, Math.ceil(weeks.length / 8)),
		"labelDisplay": "none",
		"chartTopMargin": "8",
		"chartBottomMargin": "4"
	}
	checkDarkTheme(chartConfig)
	chartConfig.paletteColors = ECONOMY_CHART_COLORS[document.documentElement.getAttribute("data-theme") === "dark" ? "dark" : "light"]
	delete chartConfig.palettecolors
	$container.insertFusionCharts({
		type: 'msline',
		width: '100%',
		height: '100%',
		dataFormat: 'json',
		containerBackgroundOpacity: '0',
		dataSource: {
			"chart": chartConfig,
			"categories": [{ "category": $.map(weeks, function(week) { return { label: week.cycle.toString() } }) }],
			"dataset": datasets,
			"trendlines": [{ "line": [{ "startvalue": options.normal, "color": "#888888", "displayvalue": "Normal", "valueOnRight": "1", "thickness": "1", "dashed": "1" }] }]
		}
	})
}

//a mark on the menu while there is news that matters and that the player has not seen
function checkWorldNews() {
	$.ajax({
		type: 'GET',
		url: "world-economy/latest-news",
		dataType: 'json',
		success: function(news) {
			if ($("#worldEconomyCanvas").is(":visible")) {
				loadWorldEconomy()
				return
			}
			var $icon = $('.left-tab .tab-icon[data-link="world"]')
			$icon.find('.newsMark').remove()
			if (news && news.id > Number(localStorage.getItem("lastReadNews") || 0)) {
				$("<div class='newsMark' style='position: absolute; right: -5px; bottom: -5px; height: 20px; width: 20px;'><img src='assets/images/icons/exclamation.png'></div>")
					.attr("title", news.headline).appendTo($icon)
			}
		}
	})
}

function markNewsAsRead(allNews) {
	var ids = $.map(allNews, function(news) { return news.id })
	if (ids.length > 0) localStorage.setItem("lastReadNews", Math.max.apply(null, ids))
	$('.left-tab .tab-icon[data-link="world"] .newsMark').remove()
}
