function showStartProfile(profile) {
    $('#profileModal .airport').text(profile.airportText)
    $('#profileModal .cash').text('$' + commaSeparateNumber(profile.cash))
    $('#profileModal').fadeIn(500)
}

function buildHqWithProfile() {
    $.ajax({
        type: 'PUT',
        url: "airlines/" + activeAirline.id + "/profile?airportId=" + activeAirportId,
        contentType: 'application/json; charset=utf-8',
        dataType: 'json',
        success: function(result) {
            closeModal($('#profileModal'))
            updateAllPanels(activeAirline.id)
            $('#planLinkFromAirportId').val(activeAirline.headquarterAirport.airportId)
            loadAllCountries() //has a home country now, reload country info
            centerMapOnHeadquarters()
            showWorldMap()
        },
        error: function(jqXHR, textStatus, errorThrown) {
            console.log(JSON.stringify(jqXHR));
            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
        }
    });
}
