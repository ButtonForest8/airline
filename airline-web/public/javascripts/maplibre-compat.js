(function(global) {
    var mapIds = 0
    var earthRadiusMeters = 6371008.8
    var defaultMapStyle = 'https://tiles.openfreemap.org/styles/liberty'

    function toLatLng(value, longitude) {
        if (value instanceof LatLng) return value
        if (Array.isArray(value)) return new LatLng(value[1], value[0])
        if (typeof value === 'number') return new LatLng(value, longitude)
        if (value && typeof value.lat === 'function') return new LatLng(value.lat(), value.lng())
        return new LatLng(value && value.lat, value && value.lng)
    }

    function coordinates(value) {
        var point = toLatLng(value)
        return [point.lng(), point.lat()]
    }

    function LatLng(latitude, longitude) {
        if (latitude && typeof latitude === 'object') {
            longitude = latitude.lng
            latitude = latitude.lat
        }
        this._lat = Number(latitude) || 0
        this._lng = Number(longitude) || 0
    }
    LatLng.prototype.lat = function() { return this._lat }
    LatLng.prototype.lng = function() { return this._lng }

    function Point(x, y) {
        this.x = x
        this.y = y
    }

    function eventHandle(remove) {
        var active = true
        return {
            remove: function() {
                if (active) {
                    active = false
                    remove()
                }
            }
        }
    }

    function initializeListeners(target) {
        target._compatListeners = target._compatListeners || {}
    }

    function emit(target, eventName, event) {
        initializeListeners(target)
        var listeners = (target._compatListeners[eventName] || []).slice()
        listeners.forEach(function(listener) {
            if (listener.active) {
                listener.callback.call(target, event || {})
                if (listener.once) listener.handle.remove()
            }
        })
    }

    function addCompatListener(target, eventName, callback, once) {
        initializeListeners(target)
        var listener = {callback: callback, once: once, active: true}
        target._compatListeners[eventName] = target._compatListeners[eventName] || []
        target._compatListeners[eventName].push(listener)
        listener.handle = eventHandle(function() {
            listener.active = false
            target._compatListeners[eventName] = target._compatListeners[eventName]
                .filter(function(existing) { return existing !== listener })
        })
        return listener.handle
    }

    function clearCompatListeners(target, eventName) {
        if (!target || !target._compatListeners) return
        Object.keys(target._compatListeners).forEach(function(name) {
            if (!eventName || eventName === name) {
                target._compatListeners[name].slice().forEach(function(listener) {
                    listener.handle.remove()
                })
            }
        })
    }

    function mapEventName(eventName) {
        if (eventName === 'zoom_changed') return 'zoomend'
        if (eventName === 'bounds_changed') return 'move'
        if (eventName === 'style_changed') return 'style.load'
        return eventName
    }

    function mapEvent(target, eventName, callback, once) {
        var nativeEvent = mapEventName(eventName)
        var handler = function(event) {
            callback.call(target, event)
            if (once) target._maplibreMap.off(nativeEvent, handler)
        }
        target._maplibreMap.on(nativeEvent, handler)
        return eventHandle(function() { target._maplibreMap.off(nativeEvent, handler) })
    }

    function controlPosition(position) {
        if (position === 'BOTTOM_LEFT') return 'bottom-left'
        if (position === 'BOTTOM_RIGHT') return 'bottom-right'
        if (position === 'TOP_CENTER') return 'top-left'
        if (position === 'TOP_RIGHT') return 'top-right'
        return 'top-left'
    }

    function CustomControl(element, position) {
        this.element = element
        this.position = position
    }
    CustomControl.prototype.onAdd = function(map) {
        var container = document.createElement('div')
        container.className = 'maplibregl-ctrl maplibre-compat-control'
        if (this.position === 'TOP_CENTER') {
            container.style.position = 'absolute'
            container.style.top = '10px'
            container.style.left = '50%'
            container.style.transform = 'translateX(-50%)'
            container.style.zIndex = '2'
            container.style.pointerEvents = 'none'
            this.element.style.pointerEvents = 'auto'
            container.appendChild(this.element)
            map.getContainer().appendChild(container)
            this._centerContainer = container
            var placeholder = document.createElement('div')
            placeholder.style.display = 'none'
            return placeholder
        }
        container.appendChild(this.element)
        return container
    }
    CustomControl.prototype.onRemove = function() {
        if (this._centerContainer && this._centerContainer.parentNode) {
            this._centerContainer.parentNode.removeChild(this._centerContainer)
            this._centerContainer = null
        }
        if (this.element.parentNode) this.element.parentNode.removeChild(this.element)
    }

    function ControlCollection(mapInstance, position) {
        this.mapInstance = mapInstance
        this.position = position
        this.items = []
    }
    ControlCollection.prototype.push = function(element) {
        this.items.push(element)
        this.mapInstance.addControl(new CustomControl(element, this.position), controlPosition(this.position))
    }
    ControlCollection.prototype.insertAt = function(index, element) {
        this.items.splice(index, 0, element)
        this.items.forEach(function(item) {
            if (item.parentNode) item.parentNode.removeChild(item)
        })
        var controls = this
        this.mapInstance._nativeControls[this.position].slice().forEach(function(control) {
            controls.mapInstance.removeControl(control)
        })
        this.mapInstance._nativeControls[this.position] = []
        this.items.forEach(function(item) {
            controls.mapInstance.addControl(new CustomControl(item, controls.position), controlPosition(controls.position))
        })
    }
    ControlCollection.prototype.getLength = function() { return this.items.length }
    ControlCollection.prototype.clear = function() {
        var controls = this.mapInstance._nativeControls[this.position] || []
        controls.slice().forEach(this.mapInstance.removeControl.bind(this.mapInstance))
        this.mapInstance._nativeControls[this.position] = []
        this.items = []
    }

    function MapInstance(container, options) {
        options = options || {}
        this._maplibreMap = new maplibregl.Map({
            container: container,
            style: typeof options.styles === 'string' ? options.styles : (global.getMapStyles ? global.getMapStyles() : defaultMapStyle),
            center: coordinates(options.center || {lat: 20, lng: 150.644}),
            zoom: options.zoom === undefined ? 2 : options.zoom,
            minZoom: options.minZoom === undefined ? 0 : options.minZoom,
            maxZoom: options.maxZoom === undefined ? 22 : options.maxZoom,
            maxBounds: [[-180, -85], [180, 85]],
            renderWorldCopies: true,
            attributionControl: true,
            dragRotate: false,
            pitchWithRotate: false
        })
        this._overlays = []
        this._nativeControls = {}
        this._listeners = {}
        this._styleReady = false
        this.controls = {}
        var instance = this
        ;['TOP_LEFT', 'TOP_CENTER', 'TOP_RIGHT', 'BOTTOM_LEFT', 'BOTTOM_RIGHT'].forEach(function(position) {
            instance._nativeControls[position] = []
            instance.controls[position] = new ControlCollection(instance, position)
        })
        this._maplibreMap.addControl(new maplibregl.NavigationControl({showCompass: false}), 'bottom-right')
        this._maplibreMap.on('zoomend', function(event) { emit(instance, 'zoom_changed', event) })
        this._maplibreMap.on('move', function(event) { emit(instance, 'bounds_changed', event) })
        this._maplibreMap.on('idle', function(event) { emit(instance, 'idle', event) })
        this._maplibreMap.on('style.load', function() {
            instance._styleReady = true
            instance._overlays.slice().forEach(function(overlay) { overlay._render() })
        })
    }

    MapInstance.prototype.on = function(eventName, callback) {
        return mapEvent(this, eventName, callback, false)
    }
    MapInstance.prototype.addListener = function(eventName, callback) {
        return this.on(eventName, callback)
    }
    MapInstance.prototype.addListenerOnce = function(eventName, callback) {
        return mapEvent(this, eventName, callback, true)
    }
    MapInstance.prototype.setZoom = function(zoom) { this._maplibreMap.setZoom(zoom) }
    MapInstance.prototype.getZoom = function() { return this._maplibreMap.getZoom() }
    MapInstance.prototype.setCenter = function(center) { this._maplibreMap.jumpTo({center: coordinates(center)}) }
    MapInstance.prototype.panTo = function(center) { this._maplibreMap.panTo(coordinates(center)) }
    MapInstance.prototype.getCenter = function() { return toLatLng(this._maplibreMap.getCenter()) }
    MapInstance.prototype.setOptions = function(options) {
        if (options.styles) {
            var style = typeof options.styles === 'string'
                ? options.styles
                : (global.getMapStyles ? global.getMapStyles() : defaultMapStyle)
            this._styleReady = false
            this._maplibreMap.setStyle(style)
        }
        if (options.minZoom !== undefined) this._maplibreMap.setMinZoom(options.minZoom)
        if (options.maxZoom !== undefined) this._maplibreMap.setMaxZoom(options.maxZoom)
    }
    MapInstance.prototype.getBounds = function() {
        var bounds = this._maplibreMap.getBounds()
        return {
            contains: function(value) {
                var point = toLatLng(value)
                return bounds.contains([point.lng(), point.lat()])
            }
        }
    }
    MapInstance.prototype.fitBounds = function(bounds, padding) {
        var southwest = toLatLng(bounds.getSouthWest ? bounds.getSouthWest() : bounds[0])
        var northeast = toLatLng(bounds.getNorthEast ? bounds.getNorthEast() : bounds[1])
        this._maplibreMap.fitBounds(
            [[southwest.lng(), southwest.lat()], [northeast.lng(), northeast.lat()]],
            {padding: padding || 20}
        )
    }
    MapInstance.prototype.resize = function() { this._maplibreMap.resize() }
    MapInstance.prototype.addControl = function(control, position) {
        this._maplibreMap.addControl(control, position || 'top-right')
        if (control instanceof CustomControl) {
            this._nativeControls[control.position].push(control)
        }
    }
    MapInstance.prototype.removeControl = function(control) {
        this._maplibreMap.removeControl(control)
        if (control instanceof CustomControl) {
            this._nativeControls[control.position] = this._nativeControls[control.position]
                .filter(function(existing) { return existing !== control })
        }
    }
    MapInstance.prototype._addOverlay = function(overlay) {
        if (this._overlays.indexOf(overlay) < 0) this._overlays.push(overlay)
        if (this._styleReady) overlay._render()
    }
    MapInstance.prototype._removeOverlay = function(overlay) {
        this._overlays = this._overlays.filter(function(existing) { return existing !== overlay })
        overlay._remove()
    }

    function Marker(options) {
        options = options || {}
        this._position = toLatLng(options.position || {lat: 0, lng: 0})
        this._icon = options.icon
        this.title = options.title || ''
        this.visible = options.visible !== false
        this.opacity = options.opacity === undefined ? 1 : options.opacity
        this.zIndex = options.zIndex || 0
        this.clickable = options.clickable !== false
        this._listeners = {}
        this._nativeMarker = null
        this.map = null
        var known = {position: true, icon: true, title: true, visible: true, opacity: true, zIndex: true, clickable: true, map: true}
        Object.keys(options).forEach(function(key) {
            if (!known[key]) this[key] = options[key]
        }, this)
        Object.defineProperty(this, 'icon', {
            configurable: true,
            get: function() { return this._icon },
            set: function(icon) { this.setIcon(icon) }
        })
        if (options.map) this.setMap(options.map)
    }
    Marker.prototype._createElement = function() {
        var element = document.createElement('div')
        element.className = 'maplibre-compat-marker'
        var icon = this._icon
        var url = typeof icon === 'string' ? icon : icon && icon.url
        if (url) {
            var image = document.createElement('img')
            image.src = url
            image.alt = this.title
            image.draggable = false
            var size = icon && (icon.scaledSize || icon.size)
            if (size) {
                image.style.width = (size.width || size.x) + 'px'
                image.style.height = (size.height || size.y) + 'px'
            }
            element.appendChild(image)
        } else {
            element.classList.add('maplibre-compat-marker-dot')
        }
        element.title = this.title
        element.style.opacity = this.opacity
        element.style.zIndex = this.zIndex
        element.style.pointerEvents = this.clickable ? 'auto' : 'none'
        element.style.display = this.visible ? '' : 'none'
        return element
    }
    Marker.prototype._createNativeMarker = function() {
        var iconAnchor = this._icon && typeof this._icon === 'object' && this._icon.anchor
        var options = {element: this._createElement()}
        if (iconAnchor) {
            options.anchor = 'top-left'
            options.offset = [-Number(iconAnchor.x || 0), -Number(iconAnchor.y || 0)]
        } else {
            options.anchor = 'bottom'
        }
        this._nativeMarker = new maplibregl.Marker(options)
            .setLngLat(coordinates(this._position))
            .addTo(this.map._maplibreMap)
        this._nativeMarker.getElement().style.zIndex = this.zIndex
        this._attachListeners()
    }
    Marker.prototype._attachListeners = function() {
        var marker = this
        Object.keys(this._listeners).forEach(function(eventName) {
            marker._listeners[eventName].forEach(function(listener) {
                if (listener.active && !listener.nativeHandler) {
                    listener.nativeHandler = function(event) {
                        listener.callback.call(marker, {latLng: marker.getPosition(), domEvent: event})
                    }
                    marker._nativeMarker.getElement().addEventListener(eventName, listener.nativeHandler)
                }
            })
        })
    }
    Marker.prototype._detachListeners = function() {
        var marker = this
        Object.keys(this._listeners).forEach(function(eventName) {
            marker._listeners[eventName].forEach(function(listener) {
                if (listener.nativeHandler && marker._nativeMarker) {
                    marker._nativeMarker.getElement().removeEventListener(eventName, listener.nativeHandler)
                    listener.nativeHandler = null
                }
            })
        })
    }
    Marker.prototype.addListener = function(eventName, callback) {
        this._listeners[eventName] = this._listeners[eventName] || []
        var listener = {callback: callback, active: true}
        this._listeners[eventName].push(listener)
        if (this._nativeMarker) this._attachListeners()
        listener.handle = eventHandle(function() {
            listener.active = false
            if (listener.nativeHandler && this._nativeMarker) {
                this._nativeMarker.getElement().removeEventListener(eventName, listener.nativeHandler)
            }
            listener.nativeHandler = null
        }.bind(this))
        return listener.handle
    }
    Marker.prototype.clearListeners = function(eventName) {
        var marker = this
        Object.keys(this._listeners).forEach(function(name) {
            if (!eventName || eventName === name) {
                marker._listeners[name].slice().forEach(function(listener) {
                    if (listener.handle) listener.handle.remove()
                })
            }
        })
    }
    Marker.prototype.setMap = function(map) {
        if (this._nativeMarker) {
            this._detachListeners()
            this._nativeMarker.remove()
            this._nativeMarker = null
        }
        this.map = map || null
        if (this.map) this._createNativeMarker()
        emit(this, 'map_changed')
    }
    Marker.prototype.getMap = function() { return this.map }
    Marker.prototype.setPosition = function(position) {
        this._position = toLatLng(position)
        if (this._nativeMarker) this._nativeMarker.setLngLat(coordinates(this._position))
        emit(this, 'position_changed')
    }
    Marker.prototype.getPosition = function() { return this._position }
    Marker.prototype.setIcon = function(icon) {
        this._icon = icon
        if (this._nativeMarker) {
            var map = this.map
            this.setMap(null)
            this.setMap(map)
        }
    }
    Marker.prototype.setTitle = function(title) {
        this.title = title
        if (this._nativeMarker) {
            this._nativeMarker.getElement().title = title
            var image = this._nativeMarker.getElement().querySelector('img')
            if (image) image.alt = title
        }
    }
    Marker.prototype.setVisible = function(visible) {
        this.visible = !!visible
        if (this._nativeMarker) this._nativeMarker.getElement().style.display = this.visible ? '' : 'none'
        emit(this, 'visible_changed')
    }
    Marker.prototype.setOpacity = function(opacity) {
        this.opacity = opacity
        if (this._nativeMarker) this._nativeMarker.getElement().style.opacity = opacity
    }
    Marker.prototype.getOpacity = function() { return this.opacity }
    Marker.prototype.setZIndex = function(zIndex) {
        this.zIndex = zIndex
        if (this._nativeMarker) this._nativeMarker.getElement().style.zIndex = zIndex
    }
    Marker.prototype.getZIndex = function() { return this.zIndex }
    Marker.prototype.bindTo = function(property, target) {
        if (property === 'visible' && target && target.addListener) {
            var marker = this
            this.setVisible(target.visible)
            target.addListener('visible_changed', function() { marker.setVisible(target.visible) })
        }
    }

    function InfoWindow(options) {
        options = options || {}
        this._popup = new maplibregl.Popup({
            closeButton: options.disableCloseButton !== true,
            closeOnClick: false,
            maxWidth: options.maxWidth ? options.maxWidth + 'px' : '300px',
            className: 'maplibre-compat-popup'
        })
        this._position = null
        this._listeners = {}
        this._popup.on('close', function() { emit(this, 'closeclick') }.bind(this))
    }
    InfoWindow.prototype.addListener = function(eventName, callback) {
        return addCompatListener(this, eventName, callback, false)
    }
    InfoWindow.prototype.setContent = function(content) {
        if (content && content.nodeType) this._popup.setDOMContent(content)
        else this._popup.setHTML(String(content || ''))
    }
    InfoWindow.prototype.setPosition = function(position) {
        this._position = toLatLng(position)
        this._popup.setLngLat(coordinates(this._position))
    }
    InfoWindow.prototype.open = function(map, marker) {
        this._map = map
        if (marker && marker.getPosition) this.setPosition(marker.getPosition())
        if (this._position) this._popup.setLngLat(coordinates(this._position))
        this._popup.addTo(map._maplibreMap)
    }
    InfoWindow.prototype.close = function() { this._popup.remove() }
    InfoWindow.prototype.setMap = function(map) {
        if (map) this.open(map)
        else this.close()
    }

    function pathArray(path) {
        return (path || []).map(function(point) { return toLatLng(point) })
    }
    function PathCollection(points) {
        this._points = points
    }
    PathCollection.prototype.getAt = function(index) { return this._points[index] }
    PathCollection.prototype.getLength = function() { return this._points.length }
    PathCollection.prototype.getArray = function() { return this._points.slice() }

    function lineCoordinates(points, geodesic) {
        if (geodesic && points.length === 2) {
            var curved = []
            for (var index = 0; index <= 32; index++) {
                var point = interpolate(points[0], points[1], index / 32)
                var longitude = point.lng()
                if (curved.length) {
                    var previousLongitude = curved[curved.length - 1][0]
                    while (longitude - previousLongitude > 180) longitude -= 360
                    while (longitude - previousLongitude < -180) longitude += 360
                }
                curved.push([longitude, point.lat()])
            }
            return curved
        }
        return points.map(coordinates)
    }

    function Polyline(options) {
        options = options || {}
        this.path = pathArray(options.path)
        this.geodesic = !!options.geodesic
        this.strokeColor = options.strokeColor || '#3388ff'
        this.strokeOpacity = options.strokeOpacity === undefined ? 1 : options.strokeOpacity
        this.strokeWeight = options.strokeWeight || 2
        this.zIndex = options.zIndex || 0
        this.icons = options.icons || []
        this._listeners = []
        this._map = null
        this._id = 'maplibre-line-' + (++mapIds)
        var known = {path: true, geodesic: true, strokeColor: true, strokeOpacity: true, strokeWeight: true, zIndex: true, icons: true, map: true}
        Object.keys(options).forEach(function(key) {
            if (!known[key]) this[key] = options[key]
        }, this)
        if (options.map) this.setMap(options.map)
    }
    Polyline.prototype.getPath = function() { return new PathCollection(this.path) }
    Polyline.prototype.setMap = function(map) {
        if (this._map) this._map._removeOverlay(this)
        this._map = map || null
        if (this._map) this._map._addOverlay(this)
    }
    Polyline.prototype.setOptions = function(options) {
        if (options.strokeColor !== undefined) this.strokeColor = options.strokeColor
        if (options.strokeOpacity !== undefined) this.strokeOpacity = options.strokeOpacity
        if (options.strokeWeight !== undefined) this.strokeWeight = options.strokeWeight
        if (options.zIndex !== undefined) this.zIndex = options.zIndex
        if (this._map && this._map._maplibreMap.getLayer(this._id + '-layer')) {
            var nativeMap = this._map._maplibreMap
            nativeMap.setPaintProperty(this._id + '-layer', 'line-color', this.strokeColor)
            nativeMap.setPaintProperty(this._id + '-layer', 'line-opacity', this.strokeOpacity)
            nativeMap.setPaintProperty(this._id + '-layer', 'line-width', this.strokeWeight)
            nativeMap.setLayoutProperty(this._id + '-layer', 'line-sort-key', this.zIndex)
        }
    }
    Polyline.prototype._render = function() {
        if (!this._map || !this.path.length || !this._map._styleReady) return
        var nativeMap = this._map._maplibreMap
        this._remove()
        nativeMap.addSource(this._id, {
            type: 'geojson',
            data: {
                type: 'Feature',
                properties: {},
                geometry: {type: 'LineString', coordinates: lineCoordinates(this.path, this.geodesic)}
            }
        })
        nativeMap.addLayer({
            id: this._id + '-layer',
            type: 'line',
            source: this._id,
            layout: {'line-cap': 'round', 'line-join': 'round', 'line-sort-key': this.zIndex},
            paint: {
                'line-color': this.strokeColor,
                'line-opacity': this.strokeOpacity,
                'line-width': this.strokeWeight
            }
        })
        this._attachListeners()
        this._renderArrow()
    }
    Polyline.prototype._renderArrow = function() {
        if (!this.icons.length || this.path.length < 2 || !this._map) return
        var first = this.path[0]
        var second = this.path[1]
        var arrow = document.createElement('div')
        arrow.className = 'maplibre-route-arrow'
        arrow.innerHTML = '<svg width="12" height="14" viewBox="0 0 12 14" aria-hidden="true"><path d="M1 1L6 12L11 1L6 4Z" fill="' + this.strokeColor + '" stroke="#fff" stroke-width="1"/></svg>'
        var lat1 = first.lat() * Math.PI / 180
        var lat2 = second.lat() * Math.PI / 180
        var deltaLng = (second.lng() - first.lng()) * Math.PI / 180
        var bearing = Math.atan2(
            Math.sin(deltaLng) * Math.cos(lat2),
            Math.cos(lat1) * Math.sin(lat2) - Math.sin(lat1) * Math.cos(lat2) * Math.cos(deltaLng)
        ) * 180 / Math.PI
        this._arrowMarker = new maplibregl.Marker({
            element: arrow,
            anchor: 'center',
            rotation: bearing,
            rotationAlignment: 'map'
        }).setLngLat(coordinates(interpolate(first, second, 0.5))).addTo(this._map._maplibreMap)
    }
    Polyline.prototype._attachListeners = function() {
        if (!this._map || !this._map._maplibreMap.getLayer(this._id + '-layer')) return
        var nativeMap = this._map._maplibreMap
        var line = this
        this._listeners.forEach(function(listener) {
            if (!listener.active || listener.nativeHandler) return
            var nativeEvent = listener.eventName === 'mouseover' ? 'mouseenter' :
                listener.eventName === 'mouseout' ? 'mouseleave' : listener.eventName
            listener.nativeEvent = nativeEvent
            listener.nativeHandler = function(event) {
                if (listener.eventName === 'mouseover') nativeMap.getCanvas().style.cursor = 'pointer'
                if (listener.eventName === 'mouseout') nativeMap.getCanvas().style.cursor = ''
                listener.callback.call(line, {
                    latLng: event.lngLat ? new LatLng(event.lngLat.lat, event.lngLat.lng) : null,
                    domEvent: event.originalEvent
                })
            }
            nativeMap.on(nativeEvent, line._id + '-layer', listener.nativeHandler)
        })
    }
    Polyline.prototype._remove = function() {
        var nativeMap = this._map && this._map._maplibreMap
        if (!nativeMap) return
        this._listeners.forEach(function(listener) {
            if (listener.nativeHandler) {
                nativeMap.off(listener.nativeEvent, this._id + '-layer', listener.nativeHandler)
                listener.nativeHandler = null
                listener.nativeEvent = null
            }
        }, this)
        if (this._arrowMarker) {
            this._arrowMarker.remove()
            this._arrowMarker = null
        }
        if (nativeMap.getLayer(this._id + '-layer')) nativeMap.removeLayer(this._id + '-layer')
        if (nativeMap.getSource(this._id)) nativeMap.removeSource(this._id)
    }
    Polyline.prototype.addListener = function(eventName, callback) {
        var listener = {eventName: eventName, callback: callback, active: true}
        this._listeners.push(listener)
        this._attachListeners()
        var line = this
        return eventHandle(function() {
            listener.active = false
            if (listener.nativeHandler && line._map) {
                line._map._maplibreMap.off(listener.nativeEvent, line._id + '-layer', listener.nativeHandler)
            }
            listener.nativeHandler = null
        })
    }
    Polyline.prototype.clearListeners = function(eventName) {
        this._listeners.slice().forEach(function(listener) {
            if (!eventName || listener.eventName === eventName) {
                listener.active = false
                if (listener.nativeHandler && this._map) {
                    this._map._maplibreMap.off(listener.nativeEvent, this._id + '-layer', listener.nativeHandler)
                }
                listener.nativeHandler = null
                listener.nativeEvent = null
            }
        }, this)
    }

    function circleCoordinates(center, radius) {
        var origin = toLatLng(center)
        var latitude = origin.lat() * Math.PI / 180
        var longitude = origin.lng() * Math.PI / 180
        var angularDistance = radius / earthRadiusMeters
        var points = []
        for (var bearing = 0; bearing <= 360; bearing += 6) {
            var bearingRadians = bearing * Math.PI / 180
            var pointLatitude = Math.asin(
                Math.sin(latitude) * Math.cos(angularDistance) +
                Math.cos(latitude) * Math.sin(angularDistance) * Math.cos(bearingRadians)
            )
            var pointLongitude = longitude + Math.atan2(
                Math.sin(bearingRadians) * Math.sin(angularDistance) * Math.cos(latitude),
                Math.cos(angularDistance) - Math.sin(latitude) * Math.sin(pointLatitude)
            )
            points.push([pointLongitude * 180 / Math.PI, pointLatitude * 180 / Math.PI])
        }
        return points
    }

    function Circle(options) {
        options = options || {}
        this.center = toLatLng(options.center)
        this.radius = options.radius || 0
        this.strokeColor = options.strokeColor || '#3388ff'
        this.strokeOpacity = options.strokeOpacity === undefined ? 1 : options.strokeOpacity
        this.strokeWeight = options.strokeWeight || 2
        this.fillColor = options.fillColor || this.strokeColor
        this.fillOpacity = options.fillOpacity === undefined ? 0.2 : options.fillOpacity
        this._map = null
        this._id = 'maplibre-circle-' + (++mapIds)
        if (options.map) this.setMap(options.map)
    }
    Circle.prototype.setMap = function(map) {
        if (this._map) this._map._removeOverlay(this)
        this._map = map || null
        if (this._map) this._map._addOverlay(this)
    }
    Circle.prototype._render = function() {
        if (!this._map || !this._map._styleReady) return
        var nativeMap = this._map._maplibreMap
        this._remove()
        nativeMap.addSource(this._id, {
            type: 'geojson',
            data: {
                type: 'Feature',
                properties: {},
                geometry: {type: 'Polygon', coordinates: [circleCoordinates(this.center, this.radius)]}
            }
        })
        nativeMap.addLayer({
            id: this._id + '-fill',
            type: 'fill',
            source: this._id,
            paint: {'fill-color': this.fillColor, 'fill-opacity': this.fillOpacity}
        })
        nativeMap.addLayer({
            id: this._id + '-line',
            type: 'line',
            source: this._id,
            paint: {
                'line-color': this.strokeColor,
                'line-opacity': this.strokeOpacity,
                'line-width': this.strokeWeight
            }
        })
    }
    Circle.prototype._remove = function() {
        var nativeMap = this._map && this._map._maplibreMap
        if (!nativeMap) return
        if (nativeMap.getLayer(this._id + '-line')) nativeMap.removeLayer(this._id + '-line')
        if (nativeMap.getLayer(this._id + '-fill')) nativeMap.removeLayer(this._id + '-fill')
        if (nativeMap.getSource(this._id)) nativeMap.removeSource(this._id)
    }

    function interpolate(from, to, fraction) {
        from = toLatLng(from)
        to = toLatLng(to)
        fraction = Math.max(0, Math.min(1, fraction))
        var lat1 = from.lat() * Math.PI / 180
        var lng1 = from.lng() * Math.PI / 180
        var lat2 = to.lat() * Math.PI / 180
        var lng2 = to.lng() * Math.PI / 180
        var angle = 2 * Math.asin(Math.sqrt(
            Math.pow(Math.sin((lat1 - lat2) / 2), 2) +
            Math.cos(lat1) * Math.cos(lat2) * Math.pow(Math.sin((lng1 - lng2) / 2), 2)
        ))
        if (angle < 0.000001) {
            return new LatLng(from.lat() + (to.lat() - from.lat()) * fraction, from.lng() + (to.lng() - from.lng()) * fraction)
        }
        var a = Math.sin((1 - fraction) * angle) / Math.sin(angle)
        var b = Math.sin(fraction * angle) / Math.sin(angle)
        var x = a * Math.cos(lat1) * Math.cos(lng1) + b * Math.cos(lat2) * Math.cos(lng2)
        var y = a * Math.cos(lat1) * Math.sin(lng1) + b * Math.cos(lat2) * Math.sin(lng2)
        var z = a * Math.sin(lat1) + b * Math.sin(lat2)
        return new LatLng(Math.atan2(z, Math.sqrt(x * x + y * y)) * 180 / Math.PI, Math.atan2(y, x) * 180 / Math.PI)
    }

    function clearListeners(target, eventName) {
        if (target instanceof Marker || target instanceof Polyline) target.clearListeners(eventName)
        else clearCompatListeners(target, eventName)
    }

    global.mapAdapter = {
        Map: MapInstance,
        Marker: Marker,
        InfoWindow: InfoWindow,
        Polyline: Polyline,
        Circle: Circle,
        LatLng: LatLng,
        Point: Point,
        SymbolPath: {FORWARD_OPEN_ARROW: 'FORWARD_OPEN_ARROW'},
        ControlPosition: {
            TOP_LEFT: 'TOP_LEFT',
            TOP_CENTER: 'TOP_CENTER',
            TOP_RIGHT: 'TOP_RIGHT',
            LEFT_BOTTOM: 'BOTTOM_LEFT',
            RIGHT_BOTTOM: 'BOTTOM_RIGHT'
        },
        event: {
        addListener: function(target, eventName, callback) {
            if (target instanceof MapInstance) return target.addListener(eventName, callback)
            if (target && target.addListener) return target.addListener(eventName, callback)
            return addCompatListener(target, eventName, callback, false)
        },
        addListenerOnce: function(target, eventName, callback) {
            if (target instanceof MapInstance) return target.addListenerOnce(eventName, callback)
            return addCompatListener(target, eventName, callback, true)
        },
        trigger: function(target, eventName) {
            if (eventName === 'resize' && target instanceof MapInstance) target.resize()
            else emit(target, eventName)
        },
            clearListeners: clearListeners,
            clearInstanceListeners: clearListeners
        },
        geometry: {spherical: {interpolate: interpolate}}
    }
})(window)
