/*
 * Rotatable 3D airplane models, shown in place of the flat illustration.
 *
 * To add a model, put <slug>.glb and a 500x200 <slug>.png poster in /public/models and list the slug below.
 * The slug is the model name in lower case with dashes, the same as for the illustrations. Bump the number whenever
 * the files change, as it is part of the URL. An airplane that looks the same as another can name that one's slug
 * instead. Models use Blender axes: nose towards -x, up +z, exported to glTF.
 *
 * All views share one WebGL context. The 3D library and each model load only when first shown. Models turn by themselves
 * until dragged, and nothing is drawn while a view is hidden or scrolled out of sight.
 */
var AIRPLANE_3D_MODELS = {
    'airbus-a220-100': 1,
    'airbus-a220-300': 1,
    'airbus-a300-600': 1,
    'airbus-a310-200': 1,
    'airbus-a310-300': 1,
    'airbus-a318': 1,
    'airbus-a319': 1,
    'airbus-a319neo': 1,
    'airbus-a320': 1,
    'airbus-a320neo': 3,
    'airbus-a321': 1,
    'airbus-a321neo': 1,
    'airbus-a321neolr': 'airbus-a321neo', // differs only in its fuel tanks
    'airbus-a321neoxlr': 1,
    'airbus-a330-200': 1,
    'airbus-a330-300': 1,
    'airbus-a330-800neo': 1,
    'airbus-a330-900neo': 1,
    'airbus-a340-200': 1,
    'airbus-a340-300': 1,
    'airbus-a340-500': 1,
    'airbus-a340-600': 1,
    'airbus-a350-800': 1,
    'airbus-a350-900': 1,
    'airbus-a350-900ulr': 'airbus-a350-900', // differs only in its fuel system
    'airbus-a350-1000': 1,
    'airbus-a380-800': 1,
    'antonov-an148': 2,
    'antonov-an-140': 2,
    'atr-42-600': 2,
    'atr-72-600': 2,
    'bae-146-200': 2,
    'beechcraft-1900d': 2,
    'beechcraft-super-king-air-200': 2,
    'boeing-717-200': 1,
    'boeing-727-200': 1,
    'boeing-737-100': 1,
    'boeing-737-200': 1,
    'boeing-737-300': 1,
    'boeing-737-400': 1,
    'boeing-737-500': 1,
    'boeing-737-600': 1,
    'boeing-737-700': 1,
    'boeing-737-700c': 1,
    'boeing-737-700er': 'boeing-737-700', // differs only in its fuel tanks
    'boeing-737-800': 1,
    'boeing-737-900': 1,
    'boeing-737-900er': 1,
    'boeing-737-max-7': 1,
    'boeing-737-max-8': 1,
    'boeing-737-max-9': 1,
    'boeing-737-max-10': 1,
    'boeing-747-8i': 1,
    'boeing-747-100': 1,
    'boeing-747-200': 1,
    'boeing-747-300': 1,
    'boeing-747-400': 1,
    'boeing-747-400er': 'boeing-747-400', // differs only in its fuel tanks
    'boeing-747sp': 1,
    'boeing-757-200': 1,
    'boeing-757-200er': 'boeing-757-200', // differs only in its weights
    'boeing-757-300': 1,
    'boeing-767-200': 1,
    'boeing-767-200er': 'boeing-767-200', // differs only in its fuel tanks
    'boeing-767-300': 1,
    'boeing-767-300er': 'boeing-767-300', // differs only in its fuel tanks
    'boeing-767-400er': 1,
    'boeing-777-8': 1,
    'boeing-777-9': 1,
    'boeing-777-200': 1,
    'boeing-777-200er': 'boeing-777-200', // differs only in its fuel tanks
    'boeing-777-200lr': 1,
    'boeing-777-300': 1,
    'boeing-777-300er': 1,
    'boeing-787-8-dreamliner': 1,
    'boeing-787-9-dreamliner': 1,
    'boeing-787-10-dreamliner': 1,
    'bombardier-crj100': 2,
    'bombardier-crj200': 'bombardier-crj100', // differs only in its engine version
    'bombardier-crj700': 2,
    'bombardier-crj900': 2,
    'bombardier-crj1000': 2,
    'bombardier-dhc-6-400': 2,
    'bombardier-dhc-8-100': 2,
    'bombardier-dhc-8-200': 'bombardier-dhc-8-100', // differs only in its engine version
    'bombardier-dhc-8-300': 2,
    'bombardier-dhc-8-400': 2,
    'bombardier-global-5000': 2,
    'bombardier-global-7500': 2,
    'bombardier-q400': 'bombardier-dhc-8-400', // the same airplane
    'britten-norman-bn-2-islander': 2,
    'britten-norman-mkiii-trislander': 2,
    'casa-cn-235': 2,
    'cessna-421': 2,
    'cessna-caravan': 4,
    'cessna-citation-x': 2,
    'comac-arj21': 2,
    'comac-c919': 2,
    'concorde': 1,
    'dassault-falcon-50': 2,
    'dornier-328-110': 2,
    'dornier-328jet': 2,
    'embraer-e175-e2': 2,
    'embraer-e190-e2': 2,
    'embraer-e195-e2': 2,
    'embraer-emb120-brasilia': 2,
    'embraer-emb170-200': 2,
    'embraer-emb190': 2,
    'embraer-erj135': 2,
    'embraer-erj140': 2,
    'embraer-erj145': 2,
    'embraer-erj145xr': 2,
    'embraer-erj170': 2,
    'embraer-erj175': 2,
    'fokker-50': 2,
    'fokker-70': 2,
    'fokker-70er': 'fokker-70', // differs only in its fuel tanks
    'fokker-100': 2,
    'gulfstream-g650er': 2,
    'ilyushin-96-400': 2,
    'ilyushin-il-18': 2,
    'ilyushin-il-62': 2,
    'ilyushin-il-86': 2,
    'ilyushin-il-96-300': 2,
    'ilyushin-il-114-100': 2,
    'ilyushin-il-114-300': 'ilyushin-il-114-100', // differs only in its engines and avionics
    'irkut-mc-21-300': 2,
    'let-l-410ng': 2,
    'let-l-410uvp-e20': 2,
    'lockheed-l-1011-1': 2,
    'lockheed-l-1011-500': 2,
    'mcdonnell-douglas-dc-8-50': 2,
    'mcdonnell-douglas-dc-10-30': 2,
    'mcdonnell-douglas-md-11': 2,
    'mcdonnell-douglas-md-81': 2,
    'mcdonnell-douglas-md-90': 2,
    'mitsubishi-mrj-90': 2,
    'mitsubishi-mrj-100': 2,
    'pilatus-pc-12': 2,
    'saab-340': 2,
    'saab-2000': 2,
    'short-330-200': 2,
    'short-360-200': 2,
    'sukhoi-superjet-100': 2,
    'tupolev-tu-134': 2,
    'tupolev-tu-144d': 1,
    'tupolev-tu-154': 2,
    'tupolev-tu-204': 2,
    'yakovlev-yak-40': 2,
    'yakovlev-yak-42': 2
}

function getAirplaneModelSlug(model) {
    return model.name.replace(/\s+/g, '-').toLowerCase()
}

// Shows the 3D model if there is one, otherwise the illustration, otherwise nothing
function showModelIllustration($container, model) {
    var slug = getAirplaneModelSlug(model)
    var modelSlug = typeof AIRPLANE_3D_MODELS[slug] === 'string' ? AIRPLANE_3D_MODELS[slug] : slug
    var version = AIRPLANE_3D_MODELS[modelSlug]

    AirplaneViewer.clear($container[0])
    if (version) {
        var path = 'assets/models/' + modelSlug
        $container.find('img').attr('src', path + '.png?v=' + version)
        $container.find('.label').hide()
        $container.show()
        AirplaneViewer.show($container[0], path + '.glb?v=' + version, model.name)
    } else if (model.imageUrl) {
        $container.find('img').attr('src', 'assets/images/airplanes/' + slug + '.png')
        $container.find('.label').show()
        $container.find('.label a').attr('href', model.imageUrl)
        $container.show()
    } else {
        $container.hide()
    }
}

var AirplaneViewer = (function() {
    var CDN = 'https://cdn.jsdelivr.net/npm/three@0.170.0/'
    var MAX_CACHED_MODELS = 6
    var FIELD_OF_VIEW = 22
    var START_AZIMUTH = -0.62                 // three-quarter view from the front left
    var ELEVATION = 7.5 * Math.PI / 180       // looking slightly down on the airplane
    var MIN_ELEVATION = 0, MAX_ELEVATION = 20 * Math.PI / 180 // how far it can be tilted by hand
    var TURN_MS = 20000                       // one full automatic turn
    var RESUME_MS = 5000                      // time without input before the automatic turn resumes

    var enginePromise = null
    var models = new Map()   // url -> promise, least recently used first
    var views = new WeakMap() // container -> view

    function loadEngine() {
        if (!enginePromise) {
            enginePromise = Promise.all([
                import(CDN + '+esm'),
                import(CDN + 'examples/jsm/loaders/GLTFLoader.js/+esm'),
                import(CDN + 'examples/jsm/loaders/DRACOLoader.js/+esm'),
                import(CDN + 'examples/jsm/environments/RoomEnvironment.js/+esm')
            ]).then(function(modules) {
                var THREE = modules[0]
                var renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true, preserveDrawingBuffer: true })
                renderer.toneMapping = THREE.ACESFilmicToneMapping
                renderer.toneMappingExposure = 0.95

                var scene = new THREE.Scene()
                var pmrem = new THREE.PMREMGenerator(renderer)
                scene.environment = pmrem.fromScene(new modules[3].RoomEnvironment(), 0.04).texture
                scene.environmentIntensity = 0.55
                pmrem.dispose()
                var sun = new THREE.DirectionalLight(0xffffff, 2.2)
                scene.add(sun, sun.target)

                var draco = new modules[2].DRACOLoader()
                draco.setDecoderPath(CDN + 'examples/jsm/libs/draco/gltf/')
                draco.setWorkerLimit(1)
                var loader = new modules[1].GLTFLoader()
                loader.setDRACOLoader(draco)
                return { THREE: THREE, renderer: renderer, scene: scene, sun: sun, loader: loader }
            })
            enginePromise.catch(function() { enginePromise = null }) // allow a retry, e.g. after a network error
        }
        return enginePromise
    }

    function loadModel(engine, url) {
        var promise = models.get(url)
        if (promise) {
            models.delete(url)
        } else {
            promise = engine.loader.loadAsync(url).then(function(gltf) {
                return createModel(engine.THREE, gltf.scene)
            })
            promise.catch(function() { models.delete(url) })
        }
        models.set(url, promise)
        if (models.size > MAX_CACHED_MODELS) {
            var oldest = models.keys().next().value
            models.get(oldest).then(function(model) { disposeModel(model.root) }, function() {})
            models.delete(oldest)
        }
        return promise
    }

    // Frees GPU memory only: three.js uploads the model again if a view still draws it
    function disposeModel(root) {
        root.traverse(function(node) {
            if (node.isMesh) {
                node.geometry.dispose()
                node.material.dispose()
            }
        })
    }

    // Finds the point to turn around, and the outline swept by a full turn: the widest radius in each thin
    // horizontal slice. That is all it takes to fit the airplane to the frame.
    function createModel(THREE, root) {
        var SLICE = 0.1, slices = new Map(), v = new THREE.Vector3()
        root.updateMatrixWorld(true)
        var center = new THREE.Box3().setFromObject(root).getCenter(new THREE.Vector3())
        root.traverse(function(node) {
            if (!node.isMesh) return
            var position = node.geometry.attributes.position
            for (var i = 0; i < position.count; i++) {
                v.fromBufferAttribute(position, i).applyMatrix4(node.matrixWorld).sub(center)
                var slice = Math.round(v.y / SLICE)
                slices.set(slice, Math.max(slices.get(slice) || 0, Math.hypot(v.x, v.z)))
            }
        })
        var points = Array.from(slices, function(entry) { return [entry[1], entry[0] * SLICE] })
        return { root: root, center: center, points: points }
    }

    // One camera distance that fits the airplane through a whole turn at any allowed tilt, so that its size never
    // changes. Turning sweeps each point around a circle, so it is enough to fit those circles. Also finds the height
    // to look at that allows the closest view.
    function fitView(model, aspect) {
        var tanV = Math.tan(FIELD_OF_VIEW * Math.PI / 360) * 0.94, tanH = tanV * aspect
        var best = { distance: Infinity }
        for (var height = -8; height <= 4; height += 0.5) {
            var distance = Math.max(fitTilt(model, height, MIN_ELEVATION, tanH, tanV),
                fitTilt(model, height, MAX_ELEVATION, tanH, tanV))
            if (distance < best.distance) best = { distance: distance, height: height }
        }
        return best
    }

    function fitTilt(model, height, elevation, tanH, tanV) {
        var ce = Math.cos(elevation), se = Math.sin(elevation), distance = 0
        for (var step = 0; step <= 16; step++) { // the other half turn is a mirror image
            var c = Math.cos(step * Math.PI / 16), s = Math.sin(step * Math.PI / 16)
            for (var i = 0; i < model.points.length; i++) {
                var radius = model.points[i][0], y = model.points[i][1] - height
                var depth = radius * c * ce + y * se
                distance = Math.max(distance, depth + radius * s / tanH, depth + Math.abs(y * ce - radius * c * se) / tanV)
            }
        }
        return distance
    }

    function placeCamera(engine, view) {
        var camera = view.camera, center = view.model.center
        if (view.fittedAspect !== camera.aspect) {
            view.fittedAspect = camera.aspect
            view.fit = fitView(view.model, camera.aspect)
        }
        var x = Math.sin(view.azimuth), z = Math.cos(view.azimuth), y = center.y + view.fit.height
        var flat = Math.cos(view.elevation) * view.fit.distance
        camera.position.set(center.x + x * flat, y + Math.sin(view.elevation) * view.fit.distance, center.z + z * flat)
        camera.lookAt(center.x, y, center.z)
        // keep the light above the viewer's left shoulder, so no side is ever left dark
        engine.sun.position.set(x * 0.8 - z * 0.6, 1.5, z * 0.8 + x * 0.6)
    }

    function draw(engine, view) {
        var width = view.container.clientWidth, height = Math.round(width * 0.4)
        if (!width) return
        var ratio = Math.min(window.devicePixelRatio || 1, 2), canvas = view.canvas
        var w = Math.round(width * ratio), h = Math.round(height * ratio)
        if (canvas.width !== w || canvas.height !== h) {
            canvas.width = w
            canvas.height = h
        }
        var size = engine.renderer.getSize(new engine.THREE.Vector2())
        if (size.x !== w || size.y !== h) engine.renderer.setSize(w, h, false)
        view.camera.aspect = w / h
        view.camera.updateProjectionMatrix()
        placeCamera(engine, view)

        engine.scene.add(view.model.root)
        engine.renderer.render(engine.scene, view.camera)
        engine.scene.remove(view.model.root)
        var context = canvas.getContext('2d')
        context.clearRect(0, 0, w, h)
        context.drawImage(engine.renderer.domElement, 0, 0)

        if (!view.ready) {
            view.ready = true
            view.container.classList.add('has3d')
        }
    }

    // Moves the airplane on by the time since the last frame. Returns whether it needs another frame.
    function advance(view, now) {
        var elapsed = Math.min(now - (view.lastFrame || now), 100) // do not jump after a pause
        view.lastFrame = now
        if (view.dragging) return false

        if (Math.abs(view.spin) > 0.00003) { // glide to a stop after a flick
            view.azimuth += view.spin * elapsed
            view.spin *= Math.exp(-elapsed / 220)
            return true
        }
        if (!view.autoTurn) return false
        if (now - view.lastInput >= RESUME_MS) {
            view.turnSpeed += (1 - view.turnSpeed) * (1 - Math.exp(-elapsed / 400)) // ease in
            view.azimuth -= view.turnSpeed * elapsed * 2 * Math.PI / TURN_MS
            view.elevation += (ELEVATION - view.elevation) * (1 - Math.exp(-elapsed / 600))
        }
        return true
    }

    function requestDraw(view) {
        if (view.frame || !view.engine || !view.visible) return
        view.frame = requestAnimationFrame(function(now) {
            view.frame = null
            if (view.closed) return
            var azimuth = view.azimuth, elevation = view.elevation
            if (advance(view, now)) requestDraw(view)
            // while waiting to resume there is nothing new to draw
            if (view.dirty || azimuth !== view.azimuth || elevation !== view.elevation) {
                view.dirty = false
                draw(view.engine, view)
            }
        })
    }

    function redraw(view) {
        view.dirty = true
        requestDraw(view)
    }

    function touched(view) {
        view.lastInput = performance.now()
        view.turnSpeed = 0
    }

    function rotate(view, azimuth, elevation) {
        view.azimuth += azimuth
        view.elevation = Math.max(MIN_ELEVATION, Math.min(MAX_ELEVATION, view.elevation + elevation))
        touched(view)
        redraw(view)
    }

    function addControls(view) {
        var canvas = view.canvas, lastX, lastY, lastMove
        canvas.addEventListener('pointerdown', function(event) {
            if (event.button) return
            canvas.setPointerCapture(event.pointerId)
            view.dragging = true
            view.spin = 0
            touched(view)
            lastX = event.clientX
            lastY = event.clientY
            lastMove = event.timeStamp
        })
        canvas.addEventListener('pointermove', function(event) {
            if (!view.dragging) return
            var speed = 3.5 / canvas.clientWidth
            var turn = -(event.clientX - lastX) * speed
            view.spin = turn / Math.max(event.timeStamp - lastMove, 4) // radians per millisecond
            rotate(view, turn, (event.clientY - lastY) * speed)
            lastX = event.clientX
            lastY = event.clientY
            lastMove = event.timeStamp
        })
        var release = function(event) {
            if (!view.dragging) return
            view.dragging = false
            if (!view.autoTurn || event.timeStamp - lastMove > 60) view.spin = 0
            touched(view)
            requestDraw(view)
        }
        canvas.addEventListener('pointerup', release)
        canvas.addEventListener('pointercancel', release)
        canvas.addEventListener('keydown', function(event) {
            var step = { ArrowLeft: [0.15, 0], ArrowRight: [-0.15, 0], ArrowUp: [0, 0.1], ArrowDown: [0, -0.1] }[event.key]
            if (!step) return
            event.preventDefault()
            view.spin = 0
            rotate(view, step[0], step[1])
        })
    }

    function clear(container) {
        var view = views.get(container)
        if (!view) return
        view.closed = true
        if (view.frame) cancelAnimationFrame(view.frame)
        view.resizeObserver.disconnect()
        view.visibilityObserver.disconnect()
        view.canvas.remove()
        view.hint.remove()
        container.classList.remove('has3d')
        views.delete(container)
    }

    function show(container, url, name) {
        clear(container)
        var canvas = document.createElement('canvas')
        canvas.className = 'airplane3d'
        canvas.tabIndex = 0
        canvas.setAttribute('role', 'img')
        canvas.setAttribute('aria-label', '3D model of the ' + name + '. Use the arrow keys to rotate.')
        var hint = document.createElement('div')
        hint.className = 'airplane3dHint'
        hint.textContent = 'Drag to rotate'
        container.append(canvas, hint)

        var view = { container: container, canvas: canvas, hint: hint, spin: 0, turnSpeed: 0, lastInput: -RESUME_MS,
                     azimuth: START_AZIMUTH, elevation: ELEVATION,
                     autoTurn: !window.matchMedia('(prefers-reduced-motion: reduce)').matches }
        view.resizeObserver = new ResizeObserver(function() { redraw(view) })
        view.resizeObserver.observe(container)
        view.visibilityObserver = new IntersectionObserver(function(entries) {
            view.visible = entries[entries.length - 1].isIntersecting
            redraw(view)
        })
        view.visibilityObserver.observe(container)
        views.set(container, view)

        loadEngine().then(function(engine) {
            if (view.closed) return // another airplane was selected in the meantime
            return loadModel(engine, url).then(function(model) {
                if (view.closed) return
                view.model = model
                view.camera = new engine.THREE.PerspectiveCamera(FIELD_OF_VIEW, 2.5, 1, 1000)
                view.engine = engine
                addControls(view)
                redraw(view)
            })
        }).catch(function(error) { // no WebGL or no network: the poster image stays
            console.warn('3D airplane model not available', error)
            if (!view.closed) clear(container)
        })
    }

    return { show: show, clear: clear }
})()
