function handlePendingActions(pendingActions) {
    $('.left-tab .tab-icon .pendingAction').remove()

    //for now only display the first one

    $.each(pendingActions, function(index, pendingAction) {
        const category = pendingAction.category
        if (category === 'ALLIANCE_PENDING_APPLICATION') {
            var $pendingActionDiv = $('<div style="position: absolute; right: -5px; bottom: -5px; height: 20px; width: 20px;" class="pendingAction"></div>').appendTo($('.left-tab .tab-icon[data-link="alliance"]'))
            var $icon = $('<img src="assets/images/icons/exclamation.png">')
            $icon.attr('title', "Pending Application")
            $pendingActionDiv.append($icon)
        } else if (category === 'PAYMENTS_OVERDUE' || category === 'BANKRUPTCY_PROTECTION') {
            var $pendingActionDiv = $('<div style="position: absolute; right: -5px; bottom: -5px; height: 20px; width: 20px;" class="pendingAction"></div>').appendTo($('.left-tab .tab-icon[data-link="bank"]'))
            var $icon = $('<img src="assets/images/icons/exclamation.png">')
            $icon.attr('title', category === 'PAYMENTS_OVERDUE' ? "Payments overdue" : "Under bankruptcy protection")
            $pendingActionDiv.append($icon)
        }
    })
}

function checkPendingActions() {
    if (activeAirline) {
        $.ajax({
            type: 'GET',
            url: "broadcaster-direct/trigger-prompts-check/" + activeAirline.id,
            contentType: 'application/json; charset=utf-8',
            dataType: 'json',
            success: function(dummy) {
                // this simply triggers it directly on the Broadcaster, which will push the update via ws channel
            },
            error: function(jqXHR, textStatus, errorThrown) {
                    console.log(JSON.stringify(jqXHR));
                    console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
            }
        });
    }
}

