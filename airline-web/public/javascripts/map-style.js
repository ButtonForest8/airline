var currentStyles

var mapStyleUrls = {
    dark: 'https://tiles.openfreemap.org/styles/dark',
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
    refreshLinks(false)
}
