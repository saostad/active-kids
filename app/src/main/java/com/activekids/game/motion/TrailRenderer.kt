package com.activekids.game.motion

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.opengl.GLES30.*
import android.opengl.GLUtils
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.roundToInt
import kotlin.random.Random

/** Draws [TrailPicture]s with OpenGL ES 3. Lives on one thread with a current context. */
internal class TrailRenderer(private val assets: AssetManager) {
    private class Mesh(val vao: Int, val indices: Int, val scale: Float)

    private inner class Program(vertex: String, fragment: String, road: Boolean = true) {
        val id = glCreateProgram()
        private val names = HashMap<String, Int>()

        init {
            val common = text("common.glsl")
            for ((kind, source) in listOf(
                GL_VERTEX_SHADER to common + (if (road) text("road.glsl") else "") + text(vertex),
                GL_FRAGMENT_SHADER to common + text(fragment),
            )) {
                val shader = glCreateShader(kind)
                glShaderSource(shader, source)
                glCompileShader(shader)
                val ok = IntArray(1)
                glGetShaderiv(shader, GL_COMPILE_STATUS, ok, 0)
                check(ok[0] == GL_TRUE) { "$vertex/$fragment: ${glGetShaderInfoLog(shader)}" }
                glAttachShader(id, shader)
                glDeleteShader(shader)
            }
            glLinkProgram(id)
            val ok = IntArray(1)
            glGetProgramiv(id, GL_LINK_STATUS, ok, 0)
            check(ok[0] == GL_TRUE) { "$vertex/$fragment: ${glGetProgramInfoLog(id)}" }
            for ((unit, block) in listOf("Sky", "Lands").withIndex()) {
                val index = glGetUniformBlockIndex(id, block)
                if (index != GL_INVALID_INDEX) glUniformBlockBinding(id, index, unit)
            }
            glUseProgram(id)
            glUniform1i(at("uNoise"), 0)
            glUniform1i(at("uPath"), 1)
            glUniform1i(at("uPanorama"), 2)
            glUniform1i(at("uStone"), 3)
            glUniform1i(at("uCoast"), 4)
            glUniform1i(at("uMaterialMaps"), 5)
        }

        fun at(name: String) = names.getOrPut(name) { glGetUniformLocation(id, name) }

        fun use(frame: TrailFrame) {
            glUseProgram(id)
            for ((i, name) in VIEW.withIndex()) glUniform4fv(at(name), 1, frame.view, i * 4)
            glUniform1f(at("uExtraWidth"), frame.extraWidth)
            val storm = frame.storm
            if (storm == null) {
                glUniform2f(at("uStorm"), 0f, 0f)
                glUniform4f(at("uLamp"), 0f, 0f, 0f, 0f)
            } else {
                glUniform2f(at("uStorm"), storm.level.toFloat(), storm.weight)
                glUniform4fv(at("uLamp"), 1, storm.lamp, 0)
            }
        }
    }

    private fun text(name: String) = assets.open("trail_dash/gl/$name").bufferedReader().use { it.readText() }

    private val thing = Program("thing.vert", "thing.frag")
    private val coast by lazy { Program("thing.vert", "coast.frag") }
    private val road = Program("road.vert", "road.frag")
    private val land = Program("land.vert", "land.frag")
    private val sky = Program("sky.vert", "sky.frag", road = false)
    private val glow = Program("glow.vert", "glow.frag")
    private val streak = Program("streak.vert", "streak.frag")
    private val action = Program("action.vert", "action.frag")
    private val weather = Program("drift.vert", "drift.frag")
    private val rain by lazy { Program("rain.vert", "rain.frag") }

    private val meshes = HashMap<String, Mesh>()
    private var joints = 0
    private var posesEach = 0
    private lateinit var poses: FloatBuffer
    private val bones = FloatArray(MAX_JOINTS * 12)

    private val skyBuffer = buffer()
    private val landBuffer = buffer()
    private val instances = buffer()
    private val glowVao = vertexArray()
    private val streakVao = vertexArray()
    private val actionVao = vertexArray()
    private val emptyVao = vertexArray()
    private val roadMesh: Mesh
    private val trackMesh: Mesh
    private val wideRoad by lazy { roadStrip(rails = false, lanes = TrailLane.wide) }
    private val wideTracks by lazy { roadStrip(rails = true, lanes = TrailLane.wide) }
    private val spanning = setOf("arch", "goal", "gantry", "tide_flags", "tide_piles", "tide_sail",
        "tide_boom", "z5c", "z7c", "lift_span", "metro_wire", "storm_brace", "pier")
    private val landMesh: Mesh
    private val noiseTex: Int
    private var flightCourse: JetstreamCourse? = null
    private var upload = ByteBuffer.allocateDirect(64 * 1024).order(ByteOrder.nativeOrder())

    init {
        loadWorld()
        roadMesh = roadStrip(rails = false)
        trackMesh = roadStrip(rails = true)
        landMesh = landSheet()
        noiseTex = noise()
        glDepthFunc(GL_LEQUAL)
        checkGl("load")
    }

    private fun vertexArray() = IntArray(1).also { glGenVertexArrays(1, it, 0) }[0]

    private fun checkGl(what: String) {
        val error = glGetError()
        check(error == GL_NO_ERROR) { "Trail Dash GL error $error in $what" }
    }

    /** See tools/blender/trail_world.py for the file. */
    private fun loadWorld() {
        val bytes = assets.open("trail_dash/world.bin").use { it.readBytes() }
        val data = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.LITTLE_ENDIAN).put(bytes).apply { rewind() }
        if (ByteArray(4).also(data::get).decodeToString() != "TRW1") throw IOException("world.bin is not a Trail Dash world")
        repeat(data.int) {
            val name = ByteArray(data.get().toInt()).also(data::get).decodeToString()
            val scale = data.float
            val vertices = data.int
            val indices = data.int
            fun take(size: Int): ByteBuffer {
                val part = data.slice().order(ByteOrder.LITTLE_ENDIAN)
                part.limit(size)
                data.position(data.position() + size)
                return part
            }
            val vao = vertexArray()
            glBindVertexArray(vao)
            glBindBuffer(GL_ARRAY_BUFFER, buffer())
            glBufferData(GL_ARRAY_BUFFER, vertices * 16, take(vertices * 16), GL_STATIC_DRAW)
            glVertexAttribPointer(0, 4, GL_SHORT, true, 16, 0)
            glVertexAttribPointer(1, 4, GL_BYTE, true, 16, 8)
            glVertexAttribPointer(2, 4, GL_UNSIGNED_BYTE, true, 16, 12)
            for (i in 0..5) glEnableVertexAttribArray(i)
            for (i in 3..5) glVertexAttribDivisor(i, 1)
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffer())
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, indices * 2, take(indices * 2), GL_STATIC_DRAW)
            glBindVertexArray(0)
            meshes[name] = Mesh(vao, indices, scale)
        }
        joints = data.get().toInt()
        posesEach = data.get().toInt() and 0xff
        check(joints == MAX_JOINTS && posesEach == TrailLeap.poseCount)
        check(data.remaining() == TrailCharacter.entries.size * posesEach * joints * 12 * Float.SIZE_BYTES)
        poses = data.slice().order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
    }

    private fun buffer() = IntArray(1).also { glGenBuffers(1, it, 0) }[0]

    private fun floats(values: FloatArray): ByteBuffer {
        if (upload.capacity() < values.size * 4) upload = ByteBuffer.allocateDirect(values.size * 8).order(ByteOrder.nativeOrder())
        upload.clear()
        upload.asFloatBuffer().put(values)
        upload.limit(values.size * 4)
        return upload
    }

    private fun static(target: Int, values: ShortArray) {
        glBindBuffer(target, buffer())
        val data = ByteBuffer.allocateDirect(values.size * 2).order(ByteOrder.nativeOrder())
        data.asShortBuffer().put(values)
        glBufferData(target, values.size * 2, data, GL_STATIC_DRAW)
    }

    /** Joins a grid of [columns] x [rows] vertices. Columns for which [gap] is true are not joined to the next one. */
    private fun gridIndices(columns: Int, rows: Int, gap: (Int) -> Boolean = { false }): ShortArray {
        val out = ArrayList<Short>(columns * rows * 6)
        for (r in 0 until rows - 1) for (c in 0 until columns - 1) {
            if (gap(c)) continue
            val a = r * columns + c
            for (i in intArrayOf(a, a + 1, a + columns + 1, a, a + columns + 1, a + columns)) out += i.toShort()
        }
        return out.toShortArray()
    }

    private fun roadStrip(rails: Boolean, lanes: List<TrailLane> = TrailLane.classic): Mesh {
        // Side, height, sideways part of the normal, part. Pairs so every face keeps its own normal.
        val profile = mutableListOf(
            floatArrayOf(-4.15f, -1.25f, -1f, 2f), floatArrayOf(-4.15f, 0.16f, -1f, 2f),
            floatArrayOf(-4.15f, 0.16f, 0f, 1f), floatArrayOf(-3.62f, 0.16f, 0f, 1f),
            floatArrayOf(-3.62f, 0.16f, 0.9f, 1f), floatArrayOf(-3.52f, 0f, 0.9f, 1f),
            floatArrayOf(-3.52f, 0f, 0f, 0f), floatArrayOf(-1.2f, 0f, 0f, 0f), floatArrayOf(1.2f, 0f, 0f, 0f), floatArrayOf(3.52f, 0f, 0f, 0f),
            floatArrayOf(3.52f, 0f, -0.9f, 1f), floatArrayOf(3.62f, 0.16f, -0.9f, 1f),
            floatArrayOf(3.62f, 0.16f, 0f, 1f), floatArrayOf(4.15f, 0.16f, 0f, 1f),
            floatArrayOf(4.15f, 0.16f, 1f, 2f), floatArrayOf(4.15f, -1.25f, 1f, 2f),
            // The underside shows inside a loop.
            floatArrayOf(4.15f, -1.25f, 0f, 3f), floatArrayOf(-4.15f, -1.25f, 0f, 3f),
        )
        if (lanes.size > TrailLane.classic.size) {
            // Translate the entire kerb cross section. The rail gauge stays in metres.
            for (v in profile) if (kotlin.math.abs(v[0]) > TrailWorld.LANE) {
                v[0] += kotlin.math.sign(v[0]) * TrailWorld.LANE
            }
        }
        if (rails) {
            // The raised steel heads are part of the road strip. Every vertex
            // follows its branch, including bends, banking and missing spans.
            val bed = buildList {
                for (lane in lanes) for (side in listOf(-1f, 1f)) {
                    val x = lane.offset * TrailWorld.LANE + side * .61f
                    add(floatArrayOf(x - .11f, 0f, 0f, 0f))
                    add(floatArrayOf(x - .09f, .083f, -.94f, 0f))
                    add(floatArrayOf(x - .065f, .108f, 0f, 0f))
                    add(floatArrayOf(x + .065f, .108f, 0f, 0f))
                    add(floatArrayOf(x + .09f, .083f, .94f, 0f))
                    add(floatArrayOf(x + .11f, 0f, 0f, 0f))
                }
            }
            profile.subList(7, 9).clear()
            profile.addAll(7, bed)
        }
        val rows = TrailCourse.NODES - 1
        val values = FloatArray(rows * profile.size * 5)
        var at = 0
        for (r in 0 until rows) for (p in profile) {
            p.copyInto(values, at)
            values[at + 4] = r.toFloat()
            at += 5
        }
        val vao = vertexArray()
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, buffer())
        glBufferData(GL_ARRAY_BUFFER, values.size * 4, floats(values), GL_STATIC_DRAW)
        glEnableVertexAttribArray(0)
        glEnableVertexAttribArray(1)
        glVertexAttribPointer(0, 4, GL_FLOAT, false, 20, 0)
        glVertexAttribPointer(1, 1, GL_FLOAT, false, 20, 16)
        val seams = setOf(1, 3, 5, profile.size - 9, profile.size - 7, profile.size - 5, profile.size - 3)
        val index = gridIndices(profile.size, rows) { it in seams }
        static(GL_ELEMENT_ARRAY_BUFFER, index)
        glBindVertexArray(0)
        return Mesh(vao, index.size, 1f)
    }

    private fun landSheet(): Mesh {
        val half = 22
        val columns = half * 2
        val rows = TrailCourse.NODES - 1
        val values = FloatArray(columns * rows * 2)
        var at = 0
        for (r in 0 until rows) for (c in 0 until columns) {
            values[at++] = if (c < half) (half - c) / -half.toFloat() else (c - half + 1) / half.toFloat()
            values[at++] = r.toFloat()
        }
        val vao = vertexArray()
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, buffer())
        glBufferData(GL_ARRAY_BUFFER, values.size * 4, floats(values), GL_STATIC_DRAW)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 8, 0)
        val index = gridIndices(columns, rows)
        static(GL_ELEMENT_ARRAY_BUFFER, index)
        glBindVertexArray(0)
        return Mesh(vao, index.size, 1f)
    }

    /** Four channels of soft noise that repeat seamlessly; everything rough or wavy in the world comes from it. */
    private fun noise(): Int {
        val n = 256
        val random = Random(7)
        val sum = FloatArray(n * n * 4)
        for (channel in 0..3) {
            var share = 0.62f
            for (cells in intArrayOf(16, 32, 64)) {
                val lattice = FloatArray(cells * cells) { random.nextFloat() }
                val size = n / cells
                for (y in 0 until n) for (x in 0 until n) {
                    val fx = (x % size) / size.toFloat()
                    val fy = (y % size) / size.toFloat()
                    val sx = fx * fx * (3 - 2 * fx)
                    val sy = fy * fy * (3 - 2 * fy)
                    fun at(i: Int, j: Int) = lattice[((y / size + j) % cells) * cells + (x / size + i) % cells]
                    val top = at(0, 0) + (at(1, 0) - at(0, 0)) * sx
                    val bottom = at(0, 1) + (at(1, 1) - at(0, 1)) * sx
                    sum[(y * n + x) * 4 + channel] += (top + (bottom - top) * sy) * share
                }
                share *= 0.42f
            }
        }
        val data = ByteBuffer.allocateDirect(sum.size)
        // Stretched around the middle so dark and light both occur.
        for (v in sum) data.put((((v / 0.99f - 0.5f) * 1.45f + 0.5f).coerceIn(0f, 1f) * 255f).roundToInt().toByte())
        data.rewind()
        val id = IntArray(1)
        glGenTextures(1, id, 0)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, id[0])
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, n, n, 0, GL_RGBA, GL_UNSIGNED_BYTE, data)
        glGenerateMipmap(GL_TEXTURE_2D)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        return id[0]
    }

    /** The road's nodes, one per row, on the second texture unit. */
    private fun pathTable(): Int {
        val id = IntArray(1)
        glGenTextures(1, id, 0)
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, id[0])
        glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA32F, PATH_COLUMNS, TrailCourse.NODES)
        for (side in intArrayOf(GL_TEXTURE_MIN_FILTER, GL_TEXTURE_MAG_FILTER)) glTexParameteri(GL_TEXTURE_2D, side, GL_NEAREST)
        return id[0]
    }

    /** One for each view: the graphics chip may still read the last one while the next is written. */
    private val paths = ArrayList<Int>()

    private fun path(view: Int, values: FloatArray) {
        while (paths.size <= view) paths += pathTable()
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, paths[view])
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, PATH_COLUMNS, TrailCourse.NODES, GL_RGBA, GL_FLOAT, floats(values))
    }

    private fun block(unit: Int, buffer: Int, values: FloatArray) {
        glBindBuffer(GL_UNIFORM_BUFFER, buffer)
        glBufferData(GL_UNIFORM_BUFFER, values.size * 4, floats(values), GL_STREAM_DRAW)
        glBindBufferBase(GL_UNIFORM_BUFFER, unit, buffer)
    }

    private fun instances(values: FloatArray) {
        glBindBuffer(GL_ARRAY_BUFFER, instances)
        glBufferData(GL_ARRAY_BUFFER, values.size * 4, floats(values), GL_STREAM_DRAW)
    }

    // One fixed-size array shared by all views, with a complete mip chain per surface.
    private val materialMaps by lazy {
        val pixels = assets.open("trail_dash/bridge.maps").use { it.readBytes() }
        val side = 256
        val layers = 8
        require(pixels.size == side * side * layers * 4)
        val id = IntArray(1).also { glGenTextures(1, it, 0) }[0]
        glBindTexture(GL_TEXTURE_2D_ARRAY, id)
        glTexStorage3D(GL_TEXTURE_2D_ARRAY, 9, GL_RGBA8, side, side, layers)
        glTexSubImage3D(GL_TEXTURE_2D_ARRAY, 0, 0, 0, 0, side, side, layers, GL_RGBA,
            GL_UNSIGNED_BYTE, ByteBuffer.allocateDirect(pixels.size).put(pixels).apply { rewind() })
        glGenerateMipmap(GL_TEXTURE_2D_ARRAY)
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        id
    }

    private val textures = HashMap<String, Int>()

    // Share the same upload between the runway, ground courses and both flight sectors.
    private fun texture(name: String): Int = textures.getOrPut(name) {
        val tex = IntArray(1)
        glGenTextures(1, tex, 0)
        glBindTexture(GL_TEXTURE_2D, tex[0])
        val bitmap = assets.open("jetstream/$name.webp").use { checkNotNull(BitmapFactory.decodeStream(it)) }
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0)
        bitmap.recycle()
        glGenerateMipmap(GL_TEXTURE_2D)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        tex[0]
    }

    private fun course() = flightCourse ?: JetstreamCourse(assets, noiseTex, ::texture) { name, scale ->
        val mesh = meshes.getValue(name)
        glBindVertexArray(mesh.vao)
        glUniform1f(scale, mesh.scale)
        glDrawElements(GL_TRIANGLES, mesh.indices, GL_UNSIGNED_SHORT, 0)
    }.also { flightCourse = it }

    fun prepareFlight(stage: TrailStage) {
        // Drivers may defer program specialization and texture uploads until
        // the first draw. Exercise both sectors before the first window swap,
        // while the loading view is still up. The first real frame clears it.
        glViewport(0, 0, 1, 1)
        for (secondHalf in listOf(false, true)) {
            val sample = RallyFrame(
                stage.flightSector(secondHalf), time = 0f, distance = 0f, position = 0f, speed = 0f,
                bank = 0f, thrust = 0f, remaining = 1f, obstacle = 0f, radius = 1f,
                sincePass = 0f, passedObstacle = 0f, span = 1f,
            )
            course().render(sample, 0, 0, 1, 1)
        }
        glBindVertexArray(0)
        checkGl("prepare flight")
    }

    fun render(picture: TrailPicture, width: Int, height: Int) {
        glDisable(GL_SCISSOR_TEST)
        glDepthMask(true)
        glClearColor(0.02f, 0.03f, 0.07f, 1f)
        glClear(GL_DEPTH_BUFFER_BIT or GL_COLOR_BUFFER_BIT)
        picture.tiles.forEachIndexed { i, tile ->
            val (left, top, wide, high) = tile.place
            // Both edges are rounded, so neighbours meet without a gap.
            val x = (left * width).roundToInt()
            val y = height - ((top + high) * height).roundToInt()
            val w = ((left + wide) * width).roundToInt() - x
            val h = height - (top * height).roundToInt() - y
            if (w < 2 || h < 2) return@forEachIndexed
            if (picture.tiles.subList(0, i).any { it.place.overlaps(tile.place) }) {
                // A view that is closing lies under the ones that take its place.
                glEnable(GL_SCISSOR_TEST)
                glScissor(x, y, w, h)
                glClear(GL_DEPTH_BUFFER_BIT)
                glDisable(GL_SCISSOR_TEST)
            }
            glViewport(x, y, w, h)
            tile.flight?.let {
                course().render(it, x, y, w, h)
                if (it.actions.isNotEmpty()) {
                    val aspect = w.toFloat() / h
                    glUseProgram(action.id)
                    glUniform4f(action.at("uJet"), it.jetX, it.jetY, it.jetScale, it.roll)
                    glUniform2f(action.at("uAttitude"), it.bank, it.pitch)
                    glUniform4f(action.at("uOptics"), flightLens(it.thrust), aspect, it.shakeX,
                        1f - 2f * flightHorizon(aspect) + it.shakeY)
                    glEnable(GL_BLEND)
                    glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
                    glDepthMask(false)
                    actions(it.actions)
                    glDepthMask(true)
                    glDisable(GL_BLEND)
                }
                return@forEachIndexed
            }
            val frame = tile.frame ?: return@forEachIndexed
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, noiseTex)
            glActiveTexture(GL_TEXTURE2)
            glBindTexture(GL_TEXTURE_2D, texture("sky"))
            glActiveTexture(GL_TEXTURE3)
            glBindTexture(GL_TEXTURE_2D, texture("mossy_rock"))
            if (frame.storm != null) {
                glActiveTexture(GL_TEXTURE5)
                glBindTexture(GL_TEXTURE_2D_ARRAY, materialMaps)
            }
            if (frame.storm != null && frame.storm.level >= 8 && frame.storm.weight > 0f) {
                post.begin(width, height, w, h, frame.bridgeLines)
                view(i, frame)
                post.finish(frame, x, y, w, h)
            } else {
                view(i, frame)
            }
        }
        glBindVertexArray(0)
        checkGl("render")
    }

    private val post by lazy { StormPost() }

    /** Reuse one set of render targets for all views, including sliding tiles. Sample only
     * the active rectangle so a view never borrows light from a previous player's picture. */
    private inner class StormPost {
        private val blur = Program("sky.vert", "bloom.frag", road = false)
        private val grade = Program("sky.vert", "grade.frag", road = false)
        private val discard = intArrayOf(GL_DEPTH_ATTACHMENT)

        private inner class Target(val depth: Boolean = false) {
            val image = IntArray(1).also { glGenTextures(1, it, 0) }[0]
            val buffer = IntArray(1).also { glGenFramebuffers(1, it, 0) }[0]
            val z = if (depth) IntArray(1).also { glGenRenderbuffers(1, it, 0) }[0] else 0
            var width = 0
            var height = 0

            fun size(w: Int, h: Int) {
                if (width == w && height == h) return
                width = w
                height = h
                glBindFramebuffer(GL_FRAMEBUFFER, buffer)
                glActiveTexture(GL_TEXTURE6)
                glBindTexture(GL_TEXTURE_2D, image)
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
                glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, image, 0)
                if (depth) {
                    glBindRenderbuffer(GL_RENDERBUFFER, z)
                    glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, w, h)
                    glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, z)
                }
                check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
                    "Bridge framebuffer incomplete at ${w}x$h"
                }
            }

            fun source(program: Program, w: Int, h: Int, halo: Boolean = false) {
                glActiveTexture(if (halo) GL_TEXTURE7 else GL_TEXTURE6)
                glBindTexture(GL_TEXTURE_2D, image)
                glUniform1i(program.at(if (halo) "uBloom" else "uScene"), if (halo) 7 else 6)
                glUniform2f(program.at(if (halo) "uGlowExtent" else "uExtent"), w.toFloat()/width, h.toFloat()/height)
                glUniform2f(program.at("uMargin"), .5f/width, .5f/height)
            }
        }
        private val full = Target(true)
        private val horizontal = Target()
        private val soft = Target()
        private fun quarter(pixels: Int) = (pixels + 3) / 4

        private var activeW = 0
        private var activeH = 0
        fun begin(width: Int, height: Int, w: Int, h: Int, lines: Int) {
            // Only the expensive water/light pass is resolution-limited. The final grade,
            // effect composite and the HUD are sampled on the original output grid.
            val scale = minOf(height, lines).toFloat() / height
            activeW = maxOf(1, (w * scale).roundToInt())
            activeH = maxOf(1, (h * scale).roundToInt())
            full.size(maxOf(1, (width * scale).roundToInt()), minOf(height, lines))
            horizontal.size(quarter(full.width), quarter(full.height))
            soft.size(horizontal.width, horizontal.height)
            glBindFramebuffer(GL_FRAMEBUFFER, full.buffer)
            glViewport(0, 0, activeW, activeH)
            glDepthMask(true)
            glClear(GL_DEPTH_BUFFER_BIT or GL_COLOR_BUFFER_BIT)
        }

        fun finish(frame: TrailFrame, x: Int, y: Int, w: Int, h: Int) {
            glInvalidateFramebuffer(GL_FRAMEBUFFER, 1, discard, 0)
            glDisable(GL_DEPTH_TEST)
            glDisable(GL_BLEND)
            glBindVertexArray(emptyVao)
            val qw = quarter(activeW)
            val qh = quarter(activeH)
            glViewport(0, 0, qw, qh)
            glBindFramebuffer(GL_FRAMEBUFFER, horizontal.buffer)
            glUseProgram(blur.id)
            full.source(blur, activeW, activeH)
            glUniform2f(blur.at("uStep"), 4f / full.width, 0f)
            glUniform1i(blur.at("uExtract"), 1)
            glDrawArrays(GL_TRIANGLES, 0, 3)
            glBindFramebuffer(GL_FRAMEBUFFER, soft.buffer)
            horizontal.source(blur, qw, qh)
            glUniform2f(blur.at("uStep"), 0f, 1f / horizontal.height)
            glUniform1i(blur.at("uExtract"), 0)
            glDrawArrays(GL_TRIANGLES, 0, 3)
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
            glViewport(x, y, w, h)
            grade.use(frame)
            full.source(grade, activeW, activeH)
            soft.source(grade, qw, qh, true)
            glDrawArrays(GL_TRIANGLES, 0, 3)
        }
    }

    private fun FloatArray.overlaps(b: FloatArray) = this[0] < b[0] + b[2] && b[0] < this[0] + this[2] && this[1] < b[1] + b[3] && b[1] < this[1] + this[3]

    private fun view(index: Int, frame: TrailFrame) {
        path(index, frame.path)
        block(0, skyBuffer, frame.sky)
        block(1, landBuffer, frame.lands)
        glEnable(GL_DEPTH_TEST)
        glDepthMask(true)
        glDisable(GL_BLEND)

        // Nearest things first: what they cover never has to be shaded.
        thing.use(frame)
        glUniform1f(thing.at("uAcross"), 1f)
        bodies(frame)
        glUniform1i(thing.at("uJoints"), 0)
        glUniform4f(thing.at("uTint"), 0f, 0f, 0f, 0f)
        if (frame.things.isNotEmpty()) {
            instances(frame.things)
            var first = 0
            var program = thing
            for ((i, name) in frame.meshes.withIndex()) {
                val mesh = meshes.getValue(name)
                val material = if (name.startsWith("shore_")) coast else thing
                if (material !== program) {
                    material.use(frame)
                    if (material !== thing) {
                        glActiveTexture(GL_TEXTURE4)
                        glBindTexture(GL_TEXTURE_2D, texture("headland"))
                    }
                    program = material
                }
                // Span the full deck without changing ceiling height, hurdle height or tunnel depth.
                val across = if (frame.extraWidth > 0f && (name in spanning || name.startsWith("cave"))) {
                    (TrailSection.HALF + frame.extraWidth) / TrailSection.HALF
                } else 1f
                glUniform1f(material.at("uAcross"), across)
                drawThings(mesh, first, frame.counts[i], material)
                first += frame.counts[i]
            }
        }
        val surface = frame.lands[7]
        val tracks = surface == TrailLook.SNOW_TRACK || surface == TrailLook.MINE_TRACK
        if (!frame.hasGlass) drawRoad(frame, surface, tracks)
        land.use(frame)
        // Handed over on their own: some drivers read zeros from the block in a vertex shader.
        for (i in 0..1) {
            val l = i * TrailLook.LAND_FLOATS
            glUniform3f(land.at("uShape[$i]"), frame.lands[l + 19], frame.lands[l + 23], frame.lands[l + 27])
        }
        glBindVertexArray(landMesh.vao)
        glDrawElements(GL_TRIANGLES, landMesh.indices, GL_UNSIGNED_SHORT, 0)
        sky.use(frame)
        glBindVertexArray(emptyVao)
        glDrawArrays(GL_TRIANGLES, 0, 3)

        // Composite the panes over the actual scenery with depth writes still on.
        // Runners, pickups and the opaque edges continue to occlude particles.
        if (frame.hasGlass) {
            glEnable(GL_BLEND)
            glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
            drawRoad(frame, surface, tracks)
        }
        glDepthMask(false)
        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        if (tracks) {
            weather.use(frame)
            glUniform1f(weather.at("uStart"), frame.roadStart)
            glUniform1i(weather.at("uSnow"), if (surface == TrailLook.SNOW_TRACK) 1 else 0)
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 288)
        }
        if ((frame.storm?.level ?: 0) >= 6) {
            rain.use(frame)
            glUniform1f(rain.at("uStart"), frame.roadStart)
            glBindVertexArray(emptyVao)
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 1536)
        }
        if (frame.glows.isNotEmpty()) {
            glow.use(frame)
            glBindVertexArray(glowVao)
            instances(frame.glows)
            quads(2, frame.glows.size / 8)
        }
        if (frame.streaks.isNotEmpty()) {
            streak.use(frame)
            glBindVertexArray(streakVao)
            instances(frame.streaks)
            quads(3, frame.streaks.size / 12)
        }
        if (frame.actions.isNotEmpty()) {
            action.use(frame)
            glUniform4f(action.at("uJet"), 0f, 0f, 0f, 0f)
            actions(frame.actions)
        }
        glDepthMask(true)
    }

    /** One upload and one draw per viewport. Each emitter feeds a whole particle group. */
    private fun actions(values: FloatArray) {
        glBindVertexArray(actionVao)
        instances(values)
        for (i in 0..1) {
            glEnableVertexAttribArray(i)
            glVertexAttribPointer(i, 4, GL_FLOAT, false, TrailEffects.FLOATS * 4, i * 16)
            glVertexAttribDivisor(i, TrailEffects.PARTICLES)
        }
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, values.size / TrailEffects.FLOATS * TrailEffects.PARTICLES)
    }

    private fun drawRoad(frame: TrailFrame, surface: Float, tracks: Boolean) {
        road.use(frame)
        glUniform1f(road.at("uStart"), frame.roadStart)
        glUniform1i(road.at("uMetro"), if (surface == TrailLook.SNOW_TRACK) 1 else 0)
        val strip = if (frame.extraWidth > 0f) {
            if (tracks) wideTracks else wideRoad
        } else if (tracks) trackMesh else roadMesh
        glBindVertexArray(strip.vao)
        glUniform2f(road.at("uPlace"), frame.road.ordinal.toFloat(), frame.lane)
        glDrawElementsInstanced(GL_TRIANGLES, strip.indices, GL_UNSIGNED_SHORT, 0, TrailRoad.entries.size)
    }

    private fun quads(attributes: Int, count: Int) {
        for (i in 0 until attributes) {
            glEnableVertexAttribArray(i)
            glVertexAttribPointer(i, 4, GL_FLOAT, false, attributes * 16, i * 16)
            glVertexAttribDivisor(i, 1)
        }
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, count)
    }

    private fun drawThings(mesh: Mesh, first: Int, count: Int, program: Program = thing) {
        glBindVertexArray(mesh.vao)
        val offset = first * TrailWorld.THING_FLOATS * 4
        for (i in 0..2) glVertexAttribPointer(3 + i, 4, GL_FLOAT, false, TrailWorld.THING_FLOATS * 4, offset + i * 16)
        glUniform1f(program.at("uScale"), mesh.scale)
        glDrawElementsInstanced(GL_TRIANGLES, mesh.indices, GL_UNSIGNED_SHORT, 0, count)
    }

    private fun bodies(frame: TrailFrame) {
        for (body in frame.runners) {
            instances(body.place)
            glUniform1i(thing.at("uJoints"), if (body.pose < 0f) 0 else joints)
            if (body.pose >= 0f) {
                pose(body.character, body.pose)
                if (body.strideWeight > 0f) pose(body.character, body.stridePose, body.strideWeight)
                glUniform4fv(thing.at("uBones"), joints * 3, bones, 0)
            }
            glUniform4fv(thing.at("uTint"), 1, body.tint, 0)
            val mesh = meshes.getValue(body.mesh)
            drawThings(mesh, 0, 1)
            if (body.highlighted) {
                // Draw expanded hulls behind the shaded body so internal seams stay clean.
                glUniform1f(thing.at("uOutline"), .019f)
                drawThings(mesh, 0, 1)
                glUniform1f(thing.at("uOutline"), -.010f)
                drawThings(mesh, 0, 1)
                glUniform1f(thing.at("uOutline"), 0f)
            }
        }
    }

    /** Blends the two stored poses around [at], so the legs move at any frame rate. */
    private fun pose(character: Int, at: Float, weight: Float = 1f) {
        val a = at.toInt().coerceIn(0, posesEach - 1)
        val b = when (a) {
            TrailWorld.RUN_POSES - 1 -> 0
            TrailWorld.RUN_POSES + TrailWorld.BOOST_POSES - 1 -> TrailWorld.RUN_POSES
            posesEach - 1 -> a
            else -> a + 1
        }
        val t = at - a
        val size = joints * 12
        val from = (character * posesEach + a) * size
        val to = (character * posesEach + b) * size
        for (i in 0 until size) {
            val value = poses.get(from + i) * (1 - t) + poses.get(to + i) * t
            bones[i] = if (weight == 1f) value else bones[i] + weight * (value - bones[i])
        }
    }

    private companion object {
        const val MAX_JOINTS = 14
        const val PATH_COLUMNS = TrailCourse.NODE_FLOATS / 4
        val VIEW = listOf("uEye", "uRight", "uUp", "uAhead", "uRunner")
    }
}
