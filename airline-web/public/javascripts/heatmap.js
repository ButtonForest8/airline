$(document).ready(function() {
    $('#heatmapControlPanel input[name=heatmapType]').change(function() {
        if (rivalMapAirlineId) {
          airlineId = rivalMapAirlineId
        } else {
          airlineId = activeAirline.id
        }

        if (airlineId) {
            updateHeatmap(airlineId)
        }
    })
})

function toggleHeatmap() {
    if ($("#heatmapControlPanel").is(":visible")) {
        closeHeatmap()
    } else {
        showHeatmap()
    }
}

function showHeatmap() {
//    var showAlliance = $("#heatmapControlPanel .showAlliance").is(":checked")
    $('#heatmapControlPanel').data('cycleDelta', 0)
    $("#heatmapControlPanel").css('display', 'flex')

    var airlineId
    if (rivalMapAirlineId) {
      airlineId = rivalMapAirlineId
    } else {
      airlineId = activeAirline.id
    }

    if (airlineId) {
        updateHeatmap(airlineId)
    }
}

function closeHeatmap() {
    clearHeatmap()
    $("#heatmapControlPanel").hide()
}

function clearHeatmap() {
    lastHeatmapLayerData = null
    if (map && map._maplibreMap) {
        removeHeatmapLayer('heatmap-positive')
        removeHeatmapLayer('heatmap-negative')
    }
}

//Scale the pixel radius with zoom to keep each point's real-world footprint roughly constant.
const HEATMAP_REFERENCE_ZOOM = 2
const HEATMAP_BASE_RADIUS_PIXELS = 20
const HEATMAP_ZOOM_GROWTH_FACTOR = 2
const HEATMAP_MIN_RADIUS_PIXELS = 20
const HEATMAP_MAX_RADIUS_PIXELS = 400
var lastHeatmapLayerData
var heatmapViewportListenerAdded = false
var heatmapViewportRedrawTimeout

function getZoomScaledRadiusPixels() {
    var radius = HEATMAP_BASE_RADIUS_PIXELS * Math.pow(HEATMAP_ZOOM_GROWTH_FACTOR, map.getZoom() - HEATMAP_REFERENCE_ZOOM)
    return Math.min(HEATMAP_MAX_RADIUS_PIXELS, Math.max(HEATMAP_MIN_RADIUS_PIXELS, radius))
}

//Shift coordinates to the world copy nearest the current center when panning across the antimeridian.
function wrapLngNearCenter(lng, centerLng) {
    return lng - Math.round((lng - centerLng) / 360) * 360
}

function ensureHeatmapViewportListener() {
    if (heatmapViewportListenerAdded) {
        return
    }
    heatmapViewportListenerAdded = true
    mapAdapter.event.addListener(map, 'bounds_changed', function() {
        if (!lastHeatmapLayerData || !$("#heatmapControlPanel").is(":visible")) {
            return
        }
        window.clearTimeout(heatmapViewportRedrawTimeout)
        heatmapViewportRedrawTimeout = window.setTimeout(renderHeatmapLayers, 600)
    })
    mapAdapter.event.addListener(map, 'style_changed', renderHeatmapLayers)
}

//log(weight + HEATMAP_LOG_OFFSET) still compresses large weights so dense hubs don't drown out sparser areas as much, and a
//bigger offset keeps the curve closer to linear for small weights (raise it to reduce how much low-loyalist areas get boosted).
const HEATMAP_LOG_OFFSET = 5
//points this weak render as effectively fully transparent anyway, so skip aggregating/rendering them entirely to cut GPU work
const HEATMAP_MIN_VISIBLE_WEIGHT = 0.1

function normalizedWeight(weight) {
    return Math.log(weight + HEATMAP_LOG_OFFSET) - Math.log(HEATMAP_LOG_OFFSET)
}

function renderHeatmapLayers() {
    if (!lastHeatmapLayerData || !$("#heatmapControlPanel").is(":visible")) return
    var nativeMap = map._maplibreMap
    if (!map._styleReady) return

    var radiusPixels = getZoomScaledRadiusPixels()
    var centerLng = wrapLngNearCenter(map.getCenter().lng(), 0)
    removeHeatmapLayer('heatmap-positive')
    removeHeatmapLayer('heatmap-negative')
    addHeatmapLayer('heatmap-positive', lastHeatmapLayerData.heatmapPositiveData,
        lastHeatmapLayerData.heatmapPositiveColorRange, radiusPixels, centerLng)
    addHeatmapLayer('heatmap-negative', lastHeatmapLayerData.heatmapNegativeData,
        lastHeatmapLayerData.heatmapNegativeColorRange, radiusPixels, centerLng)
}

function removeHeatmapLayer(id) {
    var nativeMap = map && map._maplibreMap
    if (!nativeMap) return
    if (nativeMap.getLayer(id)) nativeMap.removeLayer(id)
    if (nativeMap.getSource(id)) nativeMap.removeSource(id)
}

function addHeatmapLayer(id, points, colorRange, radiusPixels, centerLng) {
    if (!points.length || !colorRange || !colorRange.length) return
    var nativeMap = map._maplibreMap
    nativeMap.addSource(id, {
        type: 'geojson',
        data: {
            type: 'FeatureCollection',
            features: points.map(function(point) {
                return {
                    type: 'Feature',
                    properties: {weight: normalizedWeight(point.weight)},
                    geometry: {
                        type: 'Point',
                        coordinates: [wrapLngNearCenter(point.lng, centerLng), point.lat]
                    }
                }
            })
        }
    })
    nativeMap.addLayer({
        id: id,
        type: 'heatmap',
        source: id,
        paint: {
            'heatmap-weight': ['get', 'weight'],
            'heatmap-intensity': 1,
            'heatmap-radius': radiusPixels,
            'heatmap-color': heatmapColorExpression(colorRange),
            'heatmap-opacity': 0.8
        }
    })
}

function heatmapColorExpression(colorRange) {
    var expression = ['interpolate', ['linear'], ['heatmap-density']]
    colorRange.forEach(function(color, index) {
        expression.push(
            index / (colorRange.length - 1),
            'rgba(' + color[0] + ', ' + color[1] + ', ' + color[2] + ', ' + color[3] / 255 + ')'
        )
    })
    return expression
}

//Convert CSS gradients to RGBA color stops for MapLibre's heatmap-color expression.
function cssRgbaToColorRange(gradient) {
    return gradient.map(function(css, index) {
        var channels = css.match(/rgba?\(([^)]+)\)/)[1].split(',').map(function(channel) { return parseFloat(channel) })
        var alpha = index / (gradient.length - 1)
        return [channels[0], channels[1], channels[2], Math.round(alpha * 255)]
    })
}

const loyalistStatusHeatmapGradient = [
    "rgba(128, 133, 242, 0)",
    "rgba(141, 145, 243, 0.7)",
    "rgba(154, 157, 244, 0.7)",
    "rgba(167, 169, 245, 0.7)",
    "rgba(180, 181, 246, 0.7)",
    "rgba(193, 193, 247, 0.7)",
    "rgba(206, 205, 248, 0.7)",
    "rgba(219, 217, 249, 0.7)",
    "rgba(232, 229, 250, 0.7)",
    "rgba(245, 241, 251, 0.7)",
    "rgba(255, 255, 255, 1)",//
    "rgba(255, 253,  235, 1)",
    "rgba(255, 251, 215, 1)",
    "rgba(255, 249, 195, 1)",
    "rgba(255, 247, 175, 1)",
    "rgba(255, 245, 155, 1)",
    "rgba(255, 243, 135, 1)",
    "rgba(255, 241, 115, 1)",
    "rgba(255, 239, 95, 1)",
    "rgba(255, 238, 75, 1)",
    "rgba(255, 237, 52, 1)"
  ];

const loyalistTrendHeatmapPositiveGradient = [
  "rgba(40, 60, 128, 0)",
  "rgba(60, 100, 200, 0.6)",//
  "rgba(80, 120, 255, 0.8)",//
  "rgba(80, 150, 255, 1)"
];

const loyalistTrendHeatmapNegativeGradient = [
  "rgba(128, 60, 40, 0)",
  "rgba(200, 100, 60, 0.6)",//
  "rgba(255, 120, 80, 0.8)",//
  "rgba(255, 150, 80, 1)"
];

const loyalistStatusHeatmapColorRange = cssRgbaToColorRange(loyalistStatusHeatmapGradient)
const loyalistTrendHeatmapPositiveColorRange = cssRgbaToColorRange(loyalistTrendHeatmapPositiveGradient)
const loyalistTrendHeatmapNegativeColorRange = cssRgbaToColorRange(loyalistTrendHeatmapNegativeGradient)

function updateHeatmap(airlineId) {
//    $.each(historyPaths, function(index, path) { //clear all history path
//        path.setMap(null)
//        path.shadowPath.setMap(null)
//    })

    var cycleDelta = $('#heatmapControlPanel').data('cycleDelta')
    var heatmapType = $('input[name=heatmapType]:checked', '#heatmapControlPanel').val()
    $.ajax({
        type: 'GET',
        url: "airlines/" + airlineId + "/heatmap-data?heatmapType=" + heatmapType + "&cycleDelta=" + cycleDelta,
        contentType: 'application/json; charset=utf-8',
        dataType: 'json',
        success: function(result) {
            if (!$("#heatmapControlPanel").is(":visible")) { //heatmap closed already
                clearHeatmap()
                return
            }
            var heatmapPositiveData = []
            var heatmapNegativeData = []
            $.each(result.points, function(index, entry) {
              if (Math.abs(entry.weight) < HEATMAP_MIN_VISIBLE_WEIGHT) { //renders indistinguishable from background, skip aggregating/rendering it
                return
              }
              if (entry.weight >= 0) {
                heatmapPositiveData.push({lat: entry.lat, lng: entry.lng, weight: entry.weight})
              } else {
                heatmapNegativeData.push({lat: entry.lat, lng: entry.lng, weight: entry.weight * -1})
              }
            })

            var heatmapPositiveColorRange
            var heatmapNegativeColorRange
            if (heatmapType === "loyalistImpact") {
                heatmapPositiveColorRange = loyalistStatusHeatmapColorRange
            } else if (heatmapType === "loyalistTrend") {
                heatmapPositiveColorRange = loyalistTrendHeatmapPositiveColorRange
                heatmapNegativeColorRange = loyalistTrendHeatmapNegativeColorRange
            }

            lastHeatmapLayerData = {
                heatmapPositiveData: heatmapPositiveData,
                heatmapNegativeData: heatmapNegativeData,
                heatmapPositiveColorRange: heatmapPositiveColorRange,
                heatmapNegativeColorRange: heatmapNegativeColorRange
            }
            ensureHeatmapViewportListener()
            renderHeatmapLayers()

            updateHeatmapArrows(result.minDeltaCount, airlineId)
        },
        error: function(jqXHR, textStatus, errorThrown) {
	            console.log(JSON.stringify(jqXHR));
	            console.log("AJAX error: " + textStatus + ' : ' + errorThrown);
	    }
//	    ,
//	    beforeSend: function() {
//	    	$('body .loadingSpinner').show()
//	    },
//	    complete: function(){
//	    	$('body .loadingSpinner').hide()
//	    }
    });
}

function updateHeatmapArrows(minDeltaCount, airlineId) {
    var cycleDelta = $("#heatmapControlPanel").data('cycleDelta')
    var hasPrevPrev = true
    var hasPrev = true
    var hasNext = true
    var hasNextNext = true
    if (cycleDelta <= minDeltaCount) {
        hasPrev = false
    }
    if (cycleDelta - 10 < minDeltaCount) {
        hasPrevPrev = false
    }
    if (cycleDelta >= 0) {
        hasNext = false
    }
    if (cycleDelta + 10 > 0) {
        hasNextNext = false
    }

    $("#heatmapControlPanel span.cycleDeltaText").text(cycleDelta * (-10))
    $("#heatmapControlPanel img.prev").prop("onclick", null).off("click");
    if (!hasPrev) {
        $('#heatmapControlPanel img.prev').addClass('blackAndWhite')
        $('#heatmapControlPanel img.prev').removeClass('clickable')
    } else {
        $('#heatmapControlPanel img.prev').removeClass('blackAndWhite')
        $('#heatmapControlPanel img.prev').addClass('clickable')
        $("#heatmapControlPanel img.prev").click(function() {
            $("#heatmapControlPanel").data('cycleDelta', $("#heatmapControlPanel").data('cycleDelta') - 1)
            updateHeatmap(airlineId)
        })
    }
    $("#heatmapControlPanel img.prevPrev").prop("onclick", null).off("click");
    if (!hasPrevPrev) {
        $('#heatmapControlPanel img.prevPrev').addClass('blackAndWhite')
        $('#heatmapControlPanel img.prevPrev').removeClass('clickable')
    } else {
        $('#heatmapControlPanel img.prevPrev').removeClass('blackAndWhite')
        $('#heatmapControlPanel img.prevPrev').addClass('clickable')
        $("#heatmapControlPanel img.prevPrev").click(function() {
            $("#heatmapControlPanel").data('cycleDelta', $("#heatmapControlPanel").data('cycleDelta') - 10)
            updateHeatmap(airlineId)
        })
    }

    $("#heatmapControlPanel img.next").prop("onclick", null).off("click");
    if (!hasNext) {
        $('#heatmapControlPanel img.next').addClass('blackAndWhite')
        $('#heatmapControlPanel img.next').removeClass('clickable')
    } else {
        $('#heatmapControlPanel img.next').removeClass('blackAndWhite')
        $('#heatmapControlPanel img.next').addClass('clickable')
        $("#heatmapControlPanel img.next").click(function() {
            $("#heatmapControlPanel").data('cycleDelta', $("#heatmapControlPanel").data('cycleDelta') + 1)
            updateHeatmap(airlineId)
        })
    }

     $("#heatmapControlPanel img.nextNext").prop("onclick", null).off("click");
        if (!hasNextNext) {
            $('#heatmapControlPanel img.nextNext').addClass('blackAndWhite')
            $('#heatmapControlPanel img.nextNext').removeClass('clickable')
        } else {
            $('#heatmapControlPanel img.nextNext').removeClass('blackAndWhite')
            $('#heatmapControlPanel img.nextNext').addClass('clickable')
            $("#heatmapControlPanel img.nextNext").click(function() {
                $("#heatmapControlPanel").data('cycleDelta', $("#heatmapControlPanel").data('cycleDelta') + 10)
                updateHeatmap(airlineId)
            })
        }
}

