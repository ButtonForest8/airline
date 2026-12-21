var currentStyles
var pathOpacityByStyle = {
    dark: {
        highlight: 0.8,
        normal: 0.4
    },
    light: {
        highlight: 1.0,
        normal: 0.8
    }
}

var mapStyleUrls = {
    dark: 'https://tiles.openfreemap.org/styles/fiord',
    light: 'https://tiles.openfreemap.org/styles/positron'
}

function initStyles() {
    currentStyles = $.cookie('currentMapStyles') === 'light' ? 'light' : 'dark'
    $.cookie('currentMapStyles', currentStyles)
}

function getMapStyles() {
    return mapStyleUrls[currentStyles] || mapStyleUrls.dark
}

function toggleMapLight() {
    currentStyles = currentStyles === 'dark' ? 'light' : 'dark'
    $.cookie('currentMapStyles', currentStyles)
    map.setOptions({styles: getMapStyles()})
    if (typeof activeAirline !== 'undefined' && activeAirline) {
        refreshLinks(false)
    }
}
