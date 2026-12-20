var openStreetMapAirportLayer
var openStreetMapAirports = []
var openStreetMapBaseAirportIds = {}

function initOpenStreetMapMap() {
    var osmMap = L.map('map', {
        minZoom: 2,
        maxZoom: 19,
        worldCopyJump: true
    }).setView([20, 150.644], 2)

    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
        maxZoom: 19,
        attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
    }).addTo(osmMap)

    var hint = L.control({ position: 'topright' })
    hint.onAdd = function() {
        var element = L.DomUtil.create('div', 'free-market-map-hint')
        element.textContent = 'Zoom in to explore airports and choose your headquarters.'
        return element
    }
    hint.addTo(osmMap)

    openStreetMapAirportLayer = L.layerGroup().addTo(osmMap)
    return osmMap
}

function addOpenStreetMapAirportMarkers(airportList) {
    openStreetMapAirports = airportList || []
    renderOpenStreetMapAirports()
}

function clearOpenStreetMapAirportMarkers() {
    openStreetMapAirports = []
    if (openStreetMapAirportLayer) {
        openStreetMapAirportLayer.clearLayers()
    }
}

function updateOpenStreetMapAirlineMarkers(baseAirports) {
    openStreetMapBaseAirportIds = {}
    $.each(baseAirports || [], function(index, baseAirport) {
        openStreetMapBaseAirportIds[baseAirport.airportId] = baseAirport
    })
    renderOpenStreetMapAirports()
}

function renderOpenStreetMapAirports() {
    if (!openStreetMapAirportLayer || !map) {
        return
    }

    openStreetMapAirportLayer.clearLayers()
    markers = {}
    var zoom = map.getZoom()
    $.each(openStreetMapAirports, function(index, airport) {
        if (!Number.isFinite(airport.latitude) || !Number.isFinite(airport.longitude)) {
            return
        }

        var baseInfo = openStreetMapBaseAirportIds[airport.id]
        var size = Number(airport.size) || 0
        if (!baseInfo && (zoom < 4 || zoom + size / 2 < 7.5)) {
            return
        }

        var marker = L.circleMarker([airport.latitude, airport.longitude], {
            radius: baseInfo ? 7 : Math.min(7, 3 + size / 3),
            color: baseInfo ? '#8b5a00' : '#17324d',
            weight: baseInfo ? 2 : 1,
            fillColor: baseInfo ? (baseInfo.headquarter ? '#ffcc33' : '#63b4d8') : (airport.isGateway ? '#df7048' : '#ffffff'),
            fillOpacity: 0.95
        })

        marker.bindPopup(createOpenStreetMapAirportPopup(airport))
        marker.addTo(openStreetMapAirportLayer)
        markers[airport.id] = marker
    })
}

function createOpenStreetMapAirportPopup(airport) {
    var popup = document.createElement('div')
    var title = document.createElement('strong')
    title.textContent = airport.name + (airport.iata ? ' (' + airport.iata + ')' : '')
    popup.appendChild(title)

    var details = document.createElement('div')
    details.textContent = [airport.city, airport.countryCode, 'Airport size ' + airport.size]
        .filter(Boolean)
        .join(' · ')
    popup.appendChild(details)

    var baseInfo = openStreetMapBaseAirportIds[airport.id]
    if (baseInfo && baseInfo.headquarter) {
        var status = document.createElement('div')
        status.textContent = 'Your headquarters'
        popup.appendChild(status)
    } else if (activeAirline && !activeAirline.headquarterAirport) {
        var chooseButton = document.createElement('button')
        chooseButton.className = 'button'
        chooseButton.type = 'button'
        chooseButton.textContent = 'Choose as headquarters'
        chooseButton.addEventListener('click', function() {
            activeAirport = airport
            activeAirportId = airport.id
            selectHeadquarters(airport.id)
        })
        popup.appendChild(chooseButton)
    }

    return popup
}

$(function() {
    if (openStreetMapMode && map) {
        map.on('zoomend', renderOpenStreetMapAirports)
    }
})
