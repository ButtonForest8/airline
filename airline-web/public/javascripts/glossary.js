// Plain-language explanations of finance terms.
// Any element with data-term="<key>" shows its explanation when it is pointed at, focused or tapped.
// annotateTerms() adds that to labels in a statement, form or offer whose text is listed under "labels".

var GLOSSARY = {
	//running the airline
	loadFactor: { group: "Running the airline", name: "Load factor", labels: ["Load Factor"],
		text: "The share of seats that were sold. 80% means that 8 of 10 seats had a passenger." },
	lobbying: { group: "Running the airline", name: "Lobbying", labels: [],
		text: "Money spent on convincing an airport and its authorities to allow your flights. Each point costs more on routes that are expensive to open." },
	rask: { group: "Running the airline", name: "RASK", labels: ["RASK"],
		text: "Revenue per available seat kilometer: what you earn for flying one seat one kilometer, sold or not." },
	cask: { group: "Running the airline", name: "CASK", labels: ["CASK"],
		text: "Cost per available seat kilometer: what it costs to fly one seat one kilometer. You make a profit when RASK is higher than CASK." },

	//profit
	ticketRevenue: { group: "Profit", name: "Revenue", labels: ["Ticket Revenue", "Flight Revenue", "Operating Revenue"],
		text: "Everything customers paid in the period, before any costs are taken off." },
	ebitdar: { group: "Profit", name: "EBITDAR", labels: ["EBITDAR"],
		text: "Profit before interest, tax, depreciation and aircraft rent. It shows how well the flying itself pays, whether aircraft are owned or leased. Lenders use it to judge how much debt an airline can carry." },
	ebitda: { group: "Profit", name: "EBITDA", labels: ["EBITDA"],
		text: "Profit before interest, tax and depreciation. Roughly the cash the business earns before paying lenders, the tax office and for new aircraft." },
	ebit: { group: "Profit", name: "EBIT (operating profit)", labels: ["EBIT", "EBIT (Operating Profit)", "Operating Profit (EBIT)", "Operating Profit"],
		text: "Profit from running the airline, after depreciation but before interest and tax. It does not depend on how you paid for your aircraft, so it is fair for comparing airlines." },
	pretaxIncome: { group: "Profit", name: "Profit before tax (EBT)", labels: ["Profit Before Tax (EBT)"],
		text: "Operating profit less interest, and one-off gains or losses. This is what tax is worked out from." },
	netIncome: { group: "Profit", name: "Net income", labels: ["Net Income"],
		text: "What is left for the owners after every cost, interest and tax. The \"bottom line\"." },
	depreciation: { group: "Profit", name: "Depreciation", labels: ["Depreciation", "Airplane Depreciation", "Depreciation & Amortization", "Add: Depreciation & Amortization"],
		text: "An aircraft loses value as it ages. That loss is spread over its life as a weekly cost. No money leaves the bank: you paid when you bought it." },
	rouDepreciation: { group: "Profit", name: "Right-of-use depreciation", labels: ["Right-of-use Depreciation"],
		text: "The weekly cost of using leased aircraft. Together with lease interest it takes the place of rent on the income statement." },
	leaseInterest: { group: "Profit", name: "Lease interest", labels: ["Lease Interest", "of which Lease Interest"],
		text: "Rent paid later costs a bit extra, just as a loan does. That part of the rent is shown as interest. It is highest at the start of a lease." },
	capitalGain: { group: "Profit", name: "Capital gain or loss", labels: ["Capital Gains/(Losses)"],
		text: "The difference between what you got for something you sold, such as an aircraft, and its value in your books." },
	lossCarryforward: { group: "Profit", name: "Tax losses carried forward (NOLs)", labels: ["Tax Losses Carried Forward"],
		text: "Losses from earlier years that you have not used yet. They lower the tax on future profits, by up to 80% of a year's profit." },
	effectiveTaxRate: { group: "Profit", name: "Effective tax rate", labels: ["Effective Tax Rate"],
		text: "Tax as a share of profit in this period. It can differ from the official rate, for example when old losses are used." },

	//balance sheet
	currentAssets: { group: "What you own", name: "Current assets", labels: ["Total current assets"],
		text: "Cash, and things that turn into cash within a year." },
	nonCurrentAssets: { group: "What you own", name: "Non-current assets", labels: ["Total non-current assets"],
		text: "Things you use for more than a year, such as aircraft and bases." },
	bookValue: { group: "What you own", name: "Book value", labels: ["Aircraft (net of depreciation)"],
		text: "What you paid, less the depreciation so far. The price you would get in a sale can be different." },
	rouAsset: { group: "What you own", name: "Right-of-use asset", labels: ["Right-of-use assets (leased aircraft)"],
		text: "You do not own a leased aircraft, but you do have the right to fly it for years. That right is worth something, so it is listed here. It shrinks to nothing by the end of the lease." },
	leaseDeposit: { group: "What you own", name: "Security deposit", labels: ["Lease security deposits", "Lease Deposits", "Deposit due now"],
		text: "Money the lessor holds until you return the aircraft. It is still yours, but you cannot spend it." },
	deferredTaxAsset: { group: "What you own", name: "Deferred tax asset", labels: ["Deferred tax asset (NOLs)"],
		text: "Tax you will not have to pay later, because you can set earlier losses against future profits. It only helps once you make a profit." },
	fuelSwap: { group: "What you own", name: "Jet fuel swap", labels: ["Fuel Hedge Costs", "Jet Fuel Swap Cost/Penalty"],
		text: "An agreement that fixes your fuel price for a number of barrels a week. It protects you when fuel gets expensive, and costs you the discount when it gets cheap." },
	inTheMoney: { group: "What you own", name: "In the money, out of the money", labels: ["Fuel swaps in the money", "Fuel swaps out of the money", "Fuel hedge reserve (unrealized)"],
		text: "A fuel swap is \"in the money\" when fuel now costs more than your fixed price, so the swap is worth something. It is \"out of the money\" when fuel costs less. The amount is only on paper and changes every week." },

	//debt
	currentLiabilities: { group: "What you owe", name: "Current liabilities", labels: ["Total current liabilities"],
		text: "Everything you have to pay within a year. Compare it with your cash." },
	leaseLiability: { group: "What you owe", name: "Lease liability", labels: ["Lease liabilities due within 1 year", "Long-term lease liabilities", "Balance sheet liability"],
		text: "The rent you still have to pay over the rest of the lease, in today's money. It is less than all the rents added up, because money you pay later is worth less than money you pay now. You do not pay it at once." },
	ifrs16: { group: "What you owe", name: "IFRS 16", labels: [],
		text: "The accounting rule for leases. A long lease is treated much like a loan: the aircraft and the rent you owe both go on the balance sheet. Without it, an airline that leases everything would look free of debt." },
	amortizedCost: { group: "What you owe", name: "Amortized cost", labels: ["Long-term bonds (amortized cost)"],
		text: "The fee for issuing a bond is spread over its life. The bond is therefore listed slightly below what you will repay, and creeps up to that amount by the last day." },
	totalDebt: { group: "What you owe", name: "Total debt", labels: ["Total debt", "Interest-bearing debt"],
		text: "Bank loans, bonds and lease liabilities added together." },
	netDebt: { group: "What you owe", name: "Net debt", labels: ["Net debt"],
		text: "Total debt less cash: what you would still owe if you used all your cash to repay debt." },
	taxShield: { group: "What you owe", name: "Interest tax shield", labels: ["Interest Tax Shield (in WACC)"],
		text: "Interest lowers your profit, and so your tax. The tax saved this way makes debt a little cheaper than it looks." },

	//equity
	equity: { group: "Owners", name: "Equity", labels: ["Total equity", "Book equity"],
		text: "What is left for the owners if everything were turned into money at book value and all debts were paid. Assets less liabilities." },
	shareCapital: { group: "Owners", name: "Share capital", labels: ["Share capital (net of fees)"],
		text: "Money investors have paid in for new shares." },
	treasuryStock: { group: "Owners", name: "Treasury stock", labels: ["Treasury stock (buybacks)"],
		text: "Money spent on buying back your own shares. It is negative, as the money has left the airline." },
	retainedEarnings: { group: "Owners", name: "Retained earnings", labels: ["Founder capital and retained earnings"],
		text: "Your starting money plus all profits, less all losses, since the airline began." },
	dilution: { group: "Owners", name: "Dilution", labels: ["Your stake after"],
		text: "When new shares are sold, everyone who already has shares owns a smaller part of the airline. The part can still be worth more, if the new money is put to good use." },
	publicFloat: { group: "Owners", name: "Public float", labels: ["Public float"],
		text: "The part of your shares that outside investors hold." },
	marketCap: { group: "Owners", name: "Market capitalization", labels: ["Market capitalization"],
		text: "The share price times the number of shares: what all shares together are worth." },
	underwritingFee: { group: "Owners", name: "Underwriting fee", labels: ["Underwriting fee"],
		text: "What banks take for finding investors and handling the sale of your bonds or shares. It is taken off the money you receive." },

	//ratios
	debtToEquity: { group: "Key figures", name: "Debt / equity", labels: ["Debt / equity"],
		text: "How much debt there is for every dollar of the owners' money. Higher means more risk." },
	currentRatio: { group: "Key figures", name: "Current ratio", labels: ["Current ratio"],
		text: "Current assets divided by what is due within a year. Below 1 means that you need to earn or raise money during the year to pay everything." },
	equityRatio: { group: "Key figures", name: "Equity / assets", labels: ["Equity / assets"],
		text: "The share of the airline that is paid for with the owners' money. The higher it is, the more losses the airline can survive." },
	leverage: { group: "Key figures", name: "Leverage", labels: ["Leverage"],
		text: "Debt, including leases, divided by a year of EBITDAR. 3x means that it would take about three years of earnings to repay everything. The most important number for your credit rating." },
	interestCover: { group: "Key figures", name: "Interest cover", labels: ["Interest cover"],
		text: "How many times over your earnings pay the interest. At 1x everything you earn goes to lenders." },
	liquidity: { group: "Key figures", name: "Liquidity", labels: ["Liquidity"],
		text: "How long your cash would last. Airlines rarely fail because of one loss. They fail because they run out of cash." },

	//borrowing
	sofr: { group: "Borrowing", name: "SOFR", labels: [],
		text: "The base interest rate, set by the market. You pay SOFR plus an extra that depends on your credit rating." },
	bond: { group: "Borrowing", name: "Bond", labels: [],
		text: "A loan from investors instead of a bank. You pay interest every week and the whole amount on the last day." },
	coupon: { group: "Borrowing", name: "Coupon", labels: ["Coupon", "Weekly coupon"],
		text: "The interest a bond pays. The name comes from paper bonds, which had coupons to cut off and hand in." },
	faceValue: { group: "Borrowing", name: "Face value", labels: ["Face Value"],
		text: "The amount you have to repay when the bond ends." },
	yield: { group: "Borrowing", name: "Yield", labels: ["Yield", "Estimated yield"],
		text: "The yearly interest investors ask for. The riskier the airline looks and the longer the bond runs, the higher it is." },
	yieldCurve: { group: "Borrowing", name: "Yield curve", labels: ["Yield curve"],
		text: "The interest rate for each length of bond. It usually rises, because investors want more for waiting longer." },
	callable: { group: "Borrowing", name: "Callable bond", labels: ["Early repayment"],
		text: "A bond you may repay early for a small fee, after two fifths of its term. It costs slightly more interest. Handy if you expect to borrow more cheaply later. Repaying any other bond early costs about the interest investors would miss." },
	seniorBond: { group: "Borrowing", name: "Senior bond", labels: [],
		text: "An ordinary bond. If the airline fails, senior investors are paid after the banks and before junior investors." },
	juniorBond: { group: "Borrowing", name: "Junior bond", labels: ["Ranking"],
		text: "A bond that is repaid last if the airline fails, right before the owners. Investors want clearly more interest for that risk. Because it protects other lenders, only half of it counts as debt in your rating." },
	covenant: { group: "Borrowing", name: "Covenant", labels: ["Covenants", "Covenant", "Covenants for a lower rate", "Covenants for a lower yield"],
		text: "A promise to lenders, such as keeping debt below a limit, in return for lower interest. Breaking a promise to a bank costs a fee and extra interest. Promises to bond investors cannot be broken: they simply stop you from doing certain things." },
	refinancing: { group: "Borrowing", name: "Refinancing", labels: [],
		text: "Paying off old debt with new debt. The new interest rate is the one of that day, so it can be better or worse than before." },
	default: { group: "Borrowing", name: "Default", labels: [],
		text: "Not keeping your side of a loan or bond, for example by missing payments. Your rating falls and new money becomes hard to get." },
	protection: { group: "Borrowing", name: "Bankruptcy protection", labels: ["Bankruptcy Protection"],
		text: "A court stops lenders from collecting old debts for up to a year, while the airline keeps flying and works out a plan with them. Known as Chapter 11 in the United States." },
	liquidation: { group: "Borrowing", name: "Liquidation", labels: ["Proceeds of a liquidation", "In a liquidation"],
		text: "Closing the airline and selling everything to pay what is owed. Things sold in a hurry fetch less than usual." },

	//cash and value
	operatingCashFlow: { group: "Cash and value", name: "Operating cash flow", labels: ["Operating Activities", "Operating Cash Flow (pre-tax)"],
		text: "Money that came in from flying, less what was paid to keep flying. In a healthy airline this is positive most weeks." },
	investingCashFlow: { group: "Cash and value", name: "Investing cash flow (CapEx)", labels: ["Investing Activities", "Investing Cash Flow (net CapEx)"],
		text: "Money spent on things that last, such as aircraft and bases, less what you got for selling them. Usually negative while an airline grows." },
	financingCashFlow: { group: "Cash and value", name: "Financing cash flow", labels: ["Financing Activities"],
		text: "Money from lenders and investors, less what was paid back to them." },
	nopat: { group: "Cash and value", name: "NOPAT", labels: ["NOPAT"],
		text: "Net operating profit after tax: what the airline would earn if it had no debt at all." },
	freeCashFlow: { group: "Cash and value", name: "Free cash flow", labels: ["Cash FCF (after tax, pre-financing)", "Annualized free cash flow"],
		text: "The money left after running the airline and paying for aircraft. It can be used to repay debt, pay dividends or save." },
	fcff: { group: "Cash and value", name: "FCFF (unlevered free cash flow)", labels: ["Est. Unlevered FCF (FCFF)"],
		text: "Free cash flow before anything is paid to lenders. Investors use it to work out what the whole airline is worth." },
	ttm: { group: "Cash and value", name: "TTM", labels: ["Annualized TTM free cash flow"],
		text: "Trailing twelve months: the most recent year. A younger airline has its weeks so far scaled up to a year." },
	dcf: { group: "Cash and value", name: "DCF valuation", labels: [],
		text: "Discounted cash flow: an airline is worth all the money it will make in the future, with money far away counting for less. This sets the price of your shares." },
	enterpriseValue: { group: "Cash and value", name: "Enterprise value", labels: ["Enterprise value", "Enterprise value (DCF)"],
		text: "What the whole airline is worth to owners and lenders together. Take away the debt, and you have what the shares are worth." },
	wacc: { group: "Cash and value", name: "WACC", labels: ["SOFR / WACC", "Simulated SOFR / WACC"],
		text: "Weighted average cost of capital: what lenders and owners together expect to earn on their money each year. SOFR is the base interest rate it builds on. The lower the WACC, the more the airline is worth." },
	costOfEquity: { group: "Cash and value", name: "Cost of equity and debt", labels: ["Cost of equity / debt"],
		text: "The yearly return shareholders and lenders expect. Shareholders expect more, as they are paid last." },
	debtMix: { group: "Cash and value", name: "Debt mix", labels: ["Current / target debt mix"],
		text: "The share of the airline that is paid for with debt, now and at the level investors find sensible. Too little wastes a tax advantage; too much is risky." },
	distressPremium: { group: "Cash and value", name: "Distress premium", labels: ["Expected distress premium"],
		text: "Extra return investors ask for because an airline with much debt may get into trouble. It lowers the value of your shares." }
}

var glossaryKeysByLabel = {}
$.each(GLOSSARY, function(key, entry) {
	$.each(entry.labels, function(index, label) {
		glossaryKeysByLabel[label.toLowerCase()] = key
	})
})

/** marks every label inside $container that the glossary knows. Safe to call again after the content has changed */
function annotateTerms($container) {
	$container.find('.cell, h4, h5, .figureLabel').each(function() {
		var $label = $(this)
		var $only = $label.children('strong, b').length === 1 && $label.children().length === 1 ? $label.children() : $label
		if ($only.children().length || $label.is('[onclick]') || $label.closest('[data-term]').length) return
		var text = $only.text().replace(/\s+/g, ' ').trim().replace(/:$/, '')
		var key = glossaryKeysByLabel[text.toLowerCase()]
		if (key) $only.wrapInner($("<span></span>").attr("data-term", key))
	})
}

function showTermPopup(target) {
	var entry = GLOSSARY[$(target).data('term')]
	if (!entry) return
	var $popup = $('#termPopup')
	if (!$popup.length) $popup = $("<div id='termPopup' role='tooltip'></div>").appendTo('body')
	$popup.empty().append($("<b></b>").text(entry.name), $("<div></div>").text(entry.text)).show()

	var box = target.getBoundingClientRect()
	var width = $popup.outerWidth()
	var height = $popup.outerHeight()
	var fitsBelow = box.bottom + 6 + height <= window.innerHeight
	$popup.css({
		left: Math.max(8, Math.min(box.left, window.innerWidth - width - 8)),
		top: fitsBelow ? box.bottom + 6 : Math.max(8, box.top - height - 6)
	})
}

function hideTermPopup() {
	$('#termPopup').hide()
}

function showGlossary() {
	var $list = $('#glossaryModal .glossaryList').empty()
	var group
	$.each(GLOSSARY, function(key, entry) {
		if (entry.group !== group) {
			group = entry.group
			$list.append($("<h4></h4>").text(group))
		}
		$list.append($("<div class='glossaryEntry'></div>").append($("<b></b>").text(entry.name), $("<div></div>").text(entry.text)))
	})
	$('#glossaryModal .glossaryFilter').val('')
	filterGlossary('')
	$('#glossaryModal').fadeIn(200)
}

function filterGlossary(text) {
	var wanted = text.trim().toLowerCase()
	var $modal = $('#glossaryModal')
	$modal.find('.glossaryEntry').each(function() {
		$(this).toggle($(this).text().toLowerCase().indexOf(wanted) >= 0)
	})
	$modal.find('.glossaryList h4').each(function() {
		var isEmpty = $(this).nextUntil('h4').filter(function() { return $(this).css('display') !== 'none' }).length === 0
		$(this).toggle(!isEmpty)
	})
	$modal.find('.glossaryEmpty').toggle($modal.find('.glossaryEntry').filter(function() { return $(this).css('display') !== 'none' }).length === 0)
}

$(document).on('mouseenter focusin', '[data-term]', function() { showTermPopup(this) })
$(document).on('mouseleave focusout', '[data-term]', hideTermPopup)
//tutorials close when they are clicked, which should not happen to someone tapping a term in them
document.addEventListener('click', function(event) {
	var term = event.target.closest && event.target.closest('[data-term]')
	if (term) {
		event.stopPropagation()
		showTermPopup(term)
	} else {
		hideTermPopup()
	}
}, true)
document.addEventListener('scroll', hideTermPopup, true)

$(document).ready(function() {
	annotateTerms($('#officeCanvas, #bankCanvas, #leaseAirplaneModal'))
})
