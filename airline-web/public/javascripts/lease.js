// Aircraft leasing: the lease dialog, the Leases tab of the airplane screen and the lease parts of the airplane details

var leaseQuote

function money(amount) {
    return (amount < 0 ? '-$' : '$') + commaSeparateNumber(Math.abs(Math.round(amount)))
}

function leaseTermText(weeks) {
    return (weeks / 52) + " years"
}

function updateLeaseButton($button, model) {
    if (!model.leasable) {
        $button.hide()
        return
    }
    $button.show()
    if (!activeAirline) {
        return
    }
    //unlike a purchase, a lease does not require the cash price, so the purchase rejection does not apply
    if (model.rejection && !isTooExpensive(model)) {
        disableButton($button, model.rejection)
    } else {
        enableButton($button)
    }
}

function promptLeaseAirplane(modelId, fromPlanLink, explicitHomeAirportId) {
    var model = loadedModelsById[modelId]
    var $modal = $('#leaseAirplaneModal')

    $.ajax({
        type: 'GET',
        url: "airlines/" + activeAirline.id + "/lease-offers/" + modelId,
        dataType: 'json',
        success: function(quote) {
            leaseQuote = quote
            $modal.data({ modelId : modelId, fromPlanLink : fromPlanLink })
            $modal.find('.modelName').text(model.name)
            updateFleetVarietyNote($modal.find('.fleetVarietyNote'), model)
            $modal.find('.delivery').text(quote.deliveryTime == 0 ? "immediate" : quote.deliveryTime + (quote.deliveryTime == 1 ? " week" : " weeks"))
                .toggleClass('warning', quote.deliveryTime != 0)
            $modal.find('.quantity').val(1)
            $modal.find('.autoRenew').prop('checked', true)

            var $term = $modal.find('.term').empty()
            $.each(quote.offers, function(index, offer) {
                $term.append($("<option></option>").val(offer.termWeeks)
                    .text(leaseTermText(offer.termWeeks) + " at " + money(offer.weeklyRent) + " / week"))
            })
            $term.val(quote.offers[quote.offers.length - 1].termWeeks)

            var $home = $modal.find('.homeOptions').empty()
            $.each(activeAirline.baseAirports, function(index, base) {
                if (base.airportRunwayLength >= model.runwayRequirement) {
                    var option = $("<option></option>").val(base.airportId).text(getAirportText(base.city, base.airportCode))
                    if (base.headquarter) {
                        $home.prepend(option)
                    } else {
                        $home.append(option)
                    }
                }
            })
            $home.val(explicitHomeAirportId || activeAirline.headquarterAirport.airportId)
            if (!$home.val()) {
                $home.find('option:first').prop('selected', true)
            }

            loadLeaseConfigurations(modelId, model)
            updateLeaseSummary()
            $modal.fadeIn(200)
            checkTutorial('lease')
        },
        error: function(jqXHR, textStatus, errorThrown) {
            console.log("AJAX error: " + textStatus + ' : ' + errorThrown)
        }
    })
}

function loadLeaseConfigurations(modelId, model) {
    var $modal = $('#leaseAirplaneModal')
    var $options = $modal.find('.configuration-options').empty().removeData("selectedIndex")
    $modal.find('.seatConfiguration').hide()
    $.ajax({
        type: 'GET',
        url: "airlines/" + activeAirline.id + "/configurations?modelId=" + modelId,
        dataType: 'json',
        success: function(result) {
            if (result.configurations.length == 0) {
                return
            }
            var defaultIndex = 0
            $.each(result.configurations, function(index, option) {
                if (option.isDefault) {
                    defaultIndex = index
                }
            })
            $options.data({ selectedIndex : 0, optionCount : result.configurations.length })
            $modal.find('.seatConfiguration').show()
            for (var i = 0; i < result.configurations.length; i++) {
                var option = result.configurations[(i + defaultIndex) % result.configurations.length]
                var barDiv = $("<div style='width : 100%' class='configuration-option'></div>").data("configurationId", option.id)
                $options.append(barDiv)
                plotSeatConfigurationBar(barDiv, option, model.capacity, result.spaceMultipliers)
                if (i != 0) {
                    barDiv.hide()
                }
            }
            $modal.find('.seatConfiguration .button').toggle(result.configurations.length > 1)
        }
    })
}

function updateLeaseSummary() {
    var $modal = $('#leaseAirplaneModal')
    var term = Number($modal.find('.term').val())
    var offer = $.grep(leaseQuote.offers, function(entry) { return entry.termWeeks == term })[0]
    var quantity = Math.max(0, Math.floor(Number($modal.find('.quantity').val()) || 0))

    $modal.find('.weeklyRent').text(money(offer.weeklyRent * quantity))
    $modal.find('.annualRate').text((offer.annualRate * 100).toFixed(2) + "% a year of what the lessor pays for it")
    $modal.find('.deposit').text(money(offer.deposit * quantity))
    $modal.find('.totalRent').text(money(offer.totalRent * quantity))
    $modal.find('.liability').text(money(offer.liability * quantity))
    $modal.find('.buyPrice').text(money(getOrderUnitPrice(loadedModelsById[$modal.data('modelId')], quantity) * quantity))

    var $confirm = $modal.find('.confirm')
    if (leaseQuote.rejection) {
        disableButton($confirm, leaseQuote.rejection)
    } else if (quantity < 1) {
        disableButton($confirm, "Amount should not be 0")
    } else if (!$modal.find('.homeOptions').val()) {
        disableButton($confirm, "No base with a long enough runway")
    } else if (offer.deposit * quantity > activeAirline.balance) {
        disableButton($confirm, "Not enough cash for the security deposit")
    } else if (leaseQuote.price * quantity > leaseQuote.exposureRemaining) {
        disableButton($confirm, "Lessors will not take on that much exposure to your airline")
    } else {
        enableButton($confirm)
    }
}

function confirmLease() {
    var $modal = $('#leaseAirplaneModal')
    var modelId = $modal.data('modelId')
    var fromPlanLink = $modal.data('fromPlanLink')
    var $options = $modal.find('.configuration-options')
    var selectedIndex = $options.data("selectedIndex")
    var configurationId = selectedIndex === undefined ? -1 : $($options.children()[selectedIndex]).data("configurationId")

    var url = "airlines/" + activeAirline.id + "/leases?modelId=" + modelId
        + "&quantity=" + Math.floor(Number($modal.find('.quantity').val()))
        + "&homeAirportId=" + $modal.find('.homeOptions').val()
        + "&configurationId=" + configurationId
        + "&term=" + $modal.find('.term').val()
        + "&autoRenew=" + $modal.find('.autoRenew').is(':checked')

    sendLeaseRequest('PUT', url, function() {
        refreshPanels(activeAirline.id)
        closeModal($modal)
        if (fromPlanLink) {
            planLink($("#planLinkFromAirportId").val(), $("#planLinkToAirportId").val(), true)
            $("#planLinkModelSelect").data('explicitId', modelId)
        } else {
            showAirplaneCanvas()
        }
    })
}

function sendLeaseRequest(method, url, success) {
    $.ajax({
        type: method,
        url: url,
        data: JSON.stringify({}),
        contentType: 'application/json; charset=utf-8',
        dataType: 'json',
        success: success,
        error: function(jqXHR, textStatus, errorThrown) {
            console.log(JSON.stringify(jqXHR))
            alert(jqXHR.responseText || "The request failed")
        },
        beforeSend: function() {
            $('body .loadingSpinner').show()
        },
        complete: function() {
            $('body .loadingSpinner').hide()
        }
    })
}

function setLeaseAutoRenew(airplaneId, autoRenew) {
    sendLeaseRequest('PUT', "airlines/" + activeAirline.id + "/leases/" + airplaneId + "/auto-renew?autoRenew=" + autoRenew, function() {})
}

function setAllLeaseAutoRenew(autoRenew) {
    sendLeaseRequest('PUT', "airlines/" + activeAirline.id + "/lease-auto-renew?autoRenew=" + autoRenew, showLeases)
}

function terminateLease(airplaneId) {
    sendLeaseRequest('DELETE', "airlines/" + activeAirline.id + "/leases/" + airplaneId, function() {
        refreshPanels(activeAirline.id)
        closeModal($('#ownedAirplaneDetailModal'))
        showAirplaneCanvas()
    })
}

function promptTerminateLease(airplaneId, lease) {
    var net = lease.deposit - lease.terminationFee
    var message = "Return this airplane early? The termination fee is " + money(lease.terminationFee) +
        " and your deposit of " + money(lease.deposit) + " is refunded, " +
        (net >= 0 ? "so you receive " + money(net) : "so you pay " + money(-net)) + "."
    promptConfirm(message, terminateLease, airplaneId)
}

//the Leases tab
function showLeases() {
    var $table = $('#airplaneCanvas .leases .leaseTable')
    $table.children('.table-row').remove()

    $.ajax({
        type: 'GET',
        url: "airlines/" + activeAirline.id + "/airplanes",
        dataType: 'json',
        success: function(airplanes) {
            var leased = $.grep(airplanes, function(airplane) { return airplane.isLeased })
            leased.sort(function(a, b) { return a.lease.remainingPayments - b.lease.remainingPayments })

            var totalRent = 0
            var totalLiability = 0
            $table.children('.table-row').remove()
            $.each(leased, function(index, airplane) {
                var lease = airplane.lease
                totalRent += lease.weeklyRent
                totalLiability += airplane.isReady ? lease.liability : 0

                var base = $.grep(activeAirline.baseAirports, function(entry) { return entry.airportId == airplane.homeAirportId })[0]
                var $row = $("<div class='table-row clickable'></div>")
                $row.on('click', function() {
                    loadOwnedAirplaneDetails(airplane.id, $row, showAirplaneCanvas)
                })
                $row.append($("<div class='cell'></div>").text(airplane.name + " #" + airplane.id))
                $row.append($("<div class='cell'></div>").text(base ? base.airportCode : "-"))
                $row.append($("<div class='cell' align='right'></div>").text(money(lease.weeklyRent)))
                var $left = $("<div class='cell' align='right'></div>")
                    .text(!airplane.isReady ? "on order" : lease.remainingPayments + " / " + lease.termWeeks + " wks")
                if (airplane.isReady && lease.remainingPayments <= 26 && !lease.autoRenew) {
                    $left.addClass('warning').attr('title', 'Returns to the lessor soon')
                }
                $row.append($left)
                $row.append($("<div class='cell' align='right'></div>").text(airplane.isReady ? money(lease.liability) : "-"))
                $row.append($("<div class='cell' align='right'></div>").text(money(lease.terminationFee)))
                var $autoRenew = $("<input type='checkbox'>").prop('checked', lease.autoRenew)
                    .on('click', function(event) {
                        event.stopPropagation()
                        setLeaseAutoRenew(airplane.id, $(this).is(':checked'))
                        lease.autoRenew = $(this).is(':checked')
                    })
                $row.append($("<div class='cell' align='center'></div>").append($autoRenew))
                $table.append($row)
            })

            if (leased.length == 0) {
                $table.append("<div class='table-row'><div class='cell'>No leased airplanes. Popular Airbus and Boeing types can be leased from the Market tab.</div></div>")
            }

            var $summary = $('#airplaneCanvas .leases .leaseSummary')
            $summary.find('.leaseCount').text(leased.length)
            $summary.find('.leaseRentTotal').text(money(totalRent))
            $summary.find('.leaseLiabilityTotal').text(money(totalLiability))
        }
    })
}

//the owned airplane dialog shows either the sale side or the lease side
function updateAirplaneDetailsForLease(airplane) {
    var $modal = $('#ownedAirplaneDetailModal')
    $modal.find('.ownedOnly').toggle(!airplane.isLeased)
    $modal.find('.leasedOnly').toggle(!!airplane.isLeased)
    if (!airplane.isLeased) {
        return
    }
    var lease = airplane.lease
    $modal.find('.leaseRent').text(money(lease.weeklyRent) + " / week")
    $modal.find('.leaseRemaining').text(lease.remainingPayments + " of " + lease.termWeeks + " weeks")
    $modal.find('.leaseLiability').text(airplane.isReady ? money(lease.liability) : "recognized on delivery")
    $modal.find('.leaseDeposit').text(money(lease.deposit))
    $modal.find('.leaseTerminationFee').text(money(lease.terminationFee))
    $modal.find('.leaseAutoRenew').prop('checked', lease.autoRenew).off('click').on('click', function() {
        setLeaseAutoRenew(airplane.id, $(this).is(':checked'))
        $modal.data("hasChange", true)
    })

    var $terminate = $('#terminateLeaseButton')
    if (airplane.links.length > 0) {
        disableButton($terminate, "Cannot return airplanes with route assigned")
    } else {
        enableButton($terminate)
    }
    $terminate.off('click').on('click', function() {
        if (!$(this).hasClass('disabled')) {
            promptTerminateLease(airplane.id, lease)
        }
    })
}
