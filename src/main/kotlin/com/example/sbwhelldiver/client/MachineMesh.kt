package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.config.GuardDogConfigs
import com.example.sbwhelldiver.MOD_ID
import com.google.gson.*
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.*
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.*
import net.minecraft.world.phys.Vec3
import org.joml.*
import java.util.zip.GZIPInputStream

/** Authored meshes stay intact; animation changes only their node transforms. */
object MachineMesh:ResourceManagerReloadListener {
    data class NodeMotion(
        val lift: Float = 0f,
        val rotation: Quaternionf = Quaternionf(),
        val translation: Vector3f? = null,
        val axialStretch: Matrix4f? = null,
    )
    private val frvMovingNode = Regex("steering_wheel|[lr]_(?:(?:front|rear)_(?:translation|steering|rotation)|[fb]_(?:lower_wishbone|upper_wishbone|powercoupling|upper_shocks|lower_shocks|spring))")

    private data class Node(val parent:Int,val mesh:Int,val t:Vector3f,val r:Quaternionf,val s:Vector3f,val name:String)
    private data class Primitive(val material:Int,val vertices:FloatArray)
    private class Batch(val node:Int,val material:Int,val glow:Boolean,val vertices:FloatArray) {
        val geometry=MachineVertexBatch(vertices)
    }
    private data class Channel(val node:Int,val path:String,val times:FloatArray,val values:List<FloatArray>,val step:Boolean)
    private data class Exhaust(val node: Int, val origin: Vector3f, val axis: Vector3f)

    private class Model(val nodes:List<Node>,meshes:List<List<Primitive>>,val clips:Map<String,List<Channel>>,val textures:List<ResourceLocation>,val nozzles:List<net.minecraft.world.phys.Vec3>, val exhausts: List<Exhaust>, val feedSkin: FrvFeedSkin?) {
        private val independentlyRenderedNodes = setOf(
            "supply_1", "supply_2", "frame_top", "frame_bottom", "gauge_scale", "gauge_red", "roof_traverse", "roof_elevation_01", "roof_elevation_02", "roof_sensor",
            "horizontal_axis", "vertical_axis", "gun_yaw", "gun_pitch",
            "rack_lift", "front_shield", "rear_shield", "td_arm", "td_cradle", "scope_glass", "scope_shell", "scope_front_rim",
        )
        val nodeIndices by lazy { nodes.withIndex().associate { it.value.name to it.index } }
        val nodesByName by lazy { nodes.associateBy { it.name } }
        val sourceFaceCount:Int
        val batches:List<Batch>
        init {
            val bind=arrayOfNulls<Matrix4f>(nodes.size)
            fun world(i:Int):Matrix4f {bind[i]?.let{return it};val n=nodes[i];val m=Matrix4f().translationRotateScale(n.t,n.r,n.s);if(n.parent>=0)m.set(Matrix4f(world(n.parent)).mul(m));bind[i]=m;return m}
            val moving=clips.values.flatten().map{it.node}.toMutableSet()
            if (nodes.any { it.name.endsWith("_engine_vector") }) {
                exhausts.mapTo(moving) { it.node }
            }
            nodes.indices.filterTo(moving) { nodes[it].name == "gun_magazine" || nodes[it].name.matches(spareNode) || nodes[it].name.matches(c4AmmoNode) ||
                nodes[it].name.endsWith("_armed_light") || nodes[it].name.startsWith("fuel_gauge_") || nodes[it].name in independentlyRenderedNodes || frvMovingNode.matches(nodes[it].name) || nodes[it].name.matches(Regex("case_0[1-4]")) }
            // Bastion renders hull, running gear and weapon nodes independently.
            if (nodes.any { it.name == "bastion_track_l" || it.name == "Lthigh" }) moving.addAll(nodes.indices)
            val grouped=linkedMapOf<Triple<Int,Int,Boolean>,MutableList<Float>>()
            for((i,node)in nodes.withIndex())if(node.mesh>=0) {
                var anchor=i;while(anchor>=0 && anchor !in moving)anchor=nodes[anchor].parent
                val relative=if(anchor<0)Matrix4f(world(i))else Matrix4f(world(anchor)).invert().mul(world(i))
                val normals=Matrix3f(relative).invert().transpose();val position=Vector3f();val normal=Vector3f()
                val emissive=nodeNameGlow(i)
                for(primitive in meshes[node.mesh]) {
                    val data=primitive.vertices
                    val layers = when {
                        node.name == "frv_lamps_armed_light" -> listOf(true)
                        emissive -> listOf(false, true)
                        else -> listOf(false)
                    }
                    for(glow in layers) {
                        val target=grouped.getOrPut(Triple(anchor,primitive.material,glow)){ArrayList()}
                        for(k in data.indices step 8) {
                            position.set(data[k],data[k+1],data[k+2]).mulPosition(relative)
                            normal.set(data[k+5],data[k+6],data[k+7]).mul(normals).normalize()
                            target.add(position.x);target.add(position.y);target.add(position.z);target.add(data[k+3]);target.add(data[k+4]);target.add(normal.x);target.add(normal.y);target.add(normal.z)
                        }
                    }
                }
            }
            // These meshes use cutout surfaces. Draw each material together and the
            // emissive overlay afterwards instead of flushing once per animated part.
            sourceFaceCount=grouped.values.sumOf { it.size/32 }
            batches=grouped.map{(key,vertices)->Batch(key.first,key.second,key.third,PlanarMeshQuads.packQuads(vertices.toFloatArray()))}
                .sortedWith(compareBy<Batch> { it.glow }.thenBy { it.material })
        }
        private val meshCenters = meshes.map { mesh ->
            val min = Vector3f(Float.POSITIVE_INFINITY)
            val max = Vector3f(Float.NEGATIVE_INFINITY)
            val point = Vector3f()
            for (primitive in mesh) {
                val vertices = primitive.vertices
                for (i in vertices.indices step 8) {
                    point.set(vertices[i], vertices[i + 1], vertices[i + 2])
                    min.min(point); max.max(point)
                }
            }
            if (mesh.isEmpty()) Vector3f() else Vector3f(min).add(max).mul(.5f)
        }
        fun meshCenter(node: Int): Vector3f = meshCenters[nodes[node].mesh]
        private fun nodeNameGlow(i:Int)=nodes[i].name.endsWith("_window") || nodes[i].name.endsWith("_light")
        private data class PoseKey(val clip: String, val time: Float)
        private val poseCache = object : LinkedHashMap<PoseKey, List<Matrix4f>>(16, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<PoseKey, List<Matrix4f>>) = size > 8
        }
        private val stationaryClips = clips.filterValues { channels -> channels.all { it.times.size == 1 } }.keys
        val surfaceTypes = textures.map { RenderType.entityCutoutNoCull(it) }
        val blockEntitySurfaceTypes by lazy { textures.map(MachineRenderTypes::blockEntity) }
        val glowTypes = textures.map { RenderType.eyes(ResourceLocation.fromNamespaceAndPath(it.namespace,
            it.path.removeSuffix(".png")+"_glow.png")) }
        val itemFit:Pair<Vector3f,Float> by lazy {
            val transforms=pose("deploy",0f)
            val min=Vector3f(Float.POSITIVE_INFINITY);val max=Vector3f(Float.NEGATIVE_INFINITY)
            val point=Vector3f()
            for(batch in batches)if(!batch.glow)for(k in batch.vertices.indices step 8) {
                point.set(batch.vertices[k],batch.vertices[k+1],batch.vertices[k+2])
                if(batch.node>=0)point.mulPosition(transforms[batch.node])
                min.min(point);max.max(point)
            }
            val span=Vector3f(max).sub(min)
            Vector3f(min).add(max).mul(.5f) to (.9f/maxOf(span.x,span.y,span.z,.01f))
        }
        fun pose(animation:String,time:Float, engineOffsets: Map<Int, Float> = emptyMap(),
            overlay: String? = null, overlayTime: Float = 0f, motion: Vector3f? = null, spin: Float? = null, nodeMotion: Map<String, NodeMotion> = emptyMap(), overlayNodes: (String) -> Boolean = { false }):List<Matrix4f> {
            val key = PoseKey(animation, if (animation in stationaryClips || clips[animation].isNullOrEmpty()) 0f else time)
            val cacheable = overlay == null && engineOffsets.isEmpty() && motion == null && spin == null && nodeMotion.isEmpty()
            if (cacheable) poseCache[key]?.let { return it }
            val translations=nodes.map{Vector3f(it.t)};val rotations=nodes.map{Quaternionf(it.r)};val scales=nodes.map{Vector3f(it.s)}
            fun apply(c: Channel, tt: Float) {
                var i=0;while(i<c.times.lastIndex&&c.times[i+1]<=tt)i++
                val j=minOf(i+1,c.times.lastIndex);val mix=if(i==j||c.step)0f else ((tt-c.times[i])/(c.times[j]-c.times[i])).coerceIn(0f,1f)
                val a=c.values[i];val b=c.values[j]
                when(c.path){"translation"->translations[c.node].set(a[0],a[1],a[2]).lerp(Vector3f(b[0],b[1],b[2]),mix);"rotation"->rotations[c.node].set(a[0],a[1],a[2],a[3]).slerp(Quaternionf(b[0],b[1],b[2],b[3]),mix);"scale"->scales[c.node].set(a[0],a[1],a[2]).lerp(Vector3f(b[0],b[1],b[2]),mix)}
            }
            clips[animation].orEmpty().forEach { apply(it, time) }
            overlay?.let { clips[it].orEmpty().filter { c -> overlayNodes(nodes[c.node].name) }.forEach { c -> apply(c, overlayTime) } }
            // Native generic drone has separate forward/back tilt and asymmetric lateral folds.
            // Apply only those engine joints, leaving the weapon and release/return motion intact.
            motion?.let { input ->
                val neutral = clips["flight"].orEmpty().filter { it.path == "rotation" }.associateBy { it.node }
                fun thrust(clip: String, weight: Float) {
                    if (weight <= .0001f) return
                    for (c in clips[clip].orEmpty()) {
                        if (c.path != "rotation" || !nodes[c.node].name.startsWith("engine_") || nodes[c.node].name.endsWith("_rotor")) continue
                        val base = neutral[c.node]?.values?.first() ?: continue
                        val target = c.values.first()
                        val delta = Quaternionf(base[0], base[1], base[2], base[3]).invert()
                            .mul(Quaternionf(target[0], target[1], target[2], target[3]))
                        rotations[c.node].mul(Quaternionf().slerp(delta, weight.coerceAtMost(1f)))
                    }
                }
                thrust(if (input.x >= 0f) "thrust_forward" else "thrust_back", kotlin.math.abs(input.x))
                thrust(if (input.y >= 0f) "thrust_left" else "thrust_right", kotlin.math.abs(input.y))
                for (exhaust in exhausts) rotations[exhaust.node].rotateX(input.z)
            }
            spin?.let { tt -> clips["spin"].orEmpty().filter {
                nodes[it.node].name.endsWith("_rotor")
            }.forEach { apply(it, tt) } }
            if (nodeMotion.isNotEmpty()) for ((i, node) in nodes.withIndex()) {
                val offset = nodeMotion[node.name] ?: continue
                translations[i].add(0f, offset.lift, 0f)
                offset.translation?.let { translations[i].add(it) }
                rotations[i].mul(offset.rotation)
            }
            for ((node, radians) in engineOffsets) rotations[node].rotateX(radians)
            val result=arrayOfNulls<Matrix4f>(nodes.size)
            fun world(i: Int): Matrix4f {
                result[i]?.let { return it }
                val node = nodes[i]
                val matrix = Matrix4f().translationRotateScale(translations[i], rotations[i], scales[i])
                nodeMotion[node.name]?.axialStretch?.let { matrix.mul(it) }
                if (node.parent >= 0) matrix.mulLocal(world(node.parent))
                result[i] = matrix
                return matrix
            }
            val sampled = nodes.indices.map { world(it) }
            if (cacheable) {
                poseCache[key] = sampled
            }
            return sampled
        }
    }
    private var models=emptyMap<String,Model>()
    override fun onResourceManagerReload(manager:ResourceManager) {
        val dogs = listOf("guard_dog", "laser_guard_dog", "stun_guard_dog", "flame_guard_dog", "gas_guard_dog")
            .flatMap { listOf(it, it + "_backpack") }
        val withLod = listOf("bioprocessor", "refinery", "bioprocessor_container", "refinery_container") + dogs
        models=(withLod.flatMap { listOf(it, it + "_lod") } + listOf("tactical_terminal", "sample_container", "item_delivery_rack", "resupply_rack", "supply_case", "supply_backpack", "hellbomb", "hellbomb_backpack", "jump_pack", "hover_pack", "warp_pack", "shield_pack", "directional_shield", "ballistic_shield", "c4_backpack", "c4_charge", "c4_remote", "stim", "solo_silo", "silo_designator", "solo_silo_missile", "frv", "frv_bare_rims", "frv_supply", "frv_flamer", "bastion", "storm", "patriot", "emancipator", "pelican_delivery")).associateWith { name ->
            val json=manager.open(ResourceLocation.fromNamespaceAndPath(MOD_ID,"models/mesh/$name.mesh.json.gz")).use{GZIPInputStream(it).reader().use(JsonParser::parseReader)}.asJsonObject
            fun floats(a:JsonArray)=a.map{it.asFloat}.toFloatArray()
            fun vector(a:JsonArray)=floats(a).let{Vector3f(it[0],it[1],it[2])}
            val nodes=json.getAsJsonArray("nodes").map{raw->val n=raw.asJsonObject;val r=floats(n.getAsJsonArray("r"));Node(n["parent"].asInt,n["mesh"].asInt,vector(n.getAsJsonArray("t")),Quaternionf(r[0],r[1],r[2],r[3]),vector(n.getAsJsonArray("s")),n["name"].asString)}
            val meshes=json.getAsJsonArray("meshes").map{raw->raw.asJsonArray.map{value->
                val p=value.asJsonObject;val positions=p.getAsJsonArray("p").map{vector(it.asJsonArray)};val uv=p.getAsJsonArray("uv").map{floats(it.asJsonArray)};val ids=p.getAsJsonArray("indices").map{it.asInt}
                val faces=p.getAsJsonArray("faces")?.map{it.asJsonArray.map{v->v.asInt}}?:ids.chunked(3)
                val data=FloatArray(faces.size*32);var cursor=0
                for(face in faces) {
                    val a=positions[face[0]];val b=positions[face[1]];val c=positions[face[2]]
                    val normal=Vector3f(b).sub(a).cross(Vector3f(c).sub(a));if(normal.lengthSquared()>1e-15f)normal.normalize()else normal.set(0f,1f,0f)
                    for(j in 0..3){val index=face[minOf(j,face.lastIndex)];val v=positions[index];for(f in floatArrayOf(v.x,v.y,v.z,uv[index][0],uv[index][1],normal.x,normal.y,normal.z))data[cursor++]=f}
                }
                Primitive(p["material"].asInt,data)
            }}
            val clips=json.getAsJsonObject("clips").entrySet().associate{(key,value)->key to value.asJsonArray.map{raw->
                val c=raw.asJsonObject
                val times=floats(c.getAsJsonArray("times"))
                val values=c.getAsJsonArray("values").map{floats(it.asJsonArray)}
                // Constant native tracks need neither key searching nor interpolation.
                val constant=values.all { it.contentEquals(values.first()) }
                Channel(c["node"].asInt,c["path"].asString,if(constant)floatArrayOf(times.first())else times,
                    if(constant)listOf(values.first())else values,c["interpolation"].asString=="STEP")
            }}
            val count=meshes.flatten().maxOfOrNull{it.material}?:0
            val exhausts = json.getAsJsonArray("exhausts")?.map { raw ->
                val exhaust = raw.asJsonObject
                Exhaust(exhaust["node"].asInt, vector(exhaust.getAsJsonArray("origin")),
                    exhaust.getAsJsonArray("axis")?.let(::vector) ?: Vector3f(0f, 0f, 1f))
            }.orEmpty()
            val textureBase = json.get("textureBase")?.asString ?: name.removeSuffix("_lod")
            Model(nodes,meshes,clips,List(count+1){ResourceLocation.fromNamespaceAndPath(MOD_ID,"textures/mesh/${textureBase}_$it.png")},json.getAsJsonArray("nozzles").map{raw->val a=raw.asJsonArray;net.minecraft.world.phys.Vec3(a[0].asDouble,a[1].asDouble,a[2].asDouble)},exhausts,json.getAsJsonObject("feedSkin")?.let(::FrvFeedSkin))
        }
    }
    fun drawHoverPack(clip: String, time: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int,
                      thrust: Boolean, exhaust: (Vector3f, Vector3f) -> Unit) {
        val model = models["hover_pack"] ?: return
        val matrices = model.pose(clip, time)
        draw(model, clip, time, pose, buffers, light, matrices = matrices)
        if (thrust) for (nozzle in model.exhausts) {
            val matrix = matrices[nozzle.node]
            exhaust(matrix.transformPosition(Vector3f(nozzle.origin)), matrix.transformDirection(Vector3f(nozzle.axis)).normalize())
        }
    }

    fun jumpPackNozzles() = models["jump_pack"]?.nozzles.orEmpty()

    fun drawWarpPack(pose: PoseStack, buffers: MultiBufferSource, light: Int): net.minecraft.world.phys.Vec3? {
        val model = models["warp_pack"] ?: return null
        draw(model, "idle", 0f, pose, buffers, light)
        return model.nozzles.singleOrNull()
    }

    fun drawPelican(time: Float, tilt: Float, turret: net.minecraft.world.phys.Vec2, pose: PoseStack,
                    buffers: MultiBufferSource, light: Int) {
        val model = models["pelican_delivery"] ?: return
        val rad = net.minecraft.util.Mth.DEG_TO_RAD
        val angles = model.exhausts.associate { it.node to tilt * rad }
        val turretMotion = mapOf(
            "gun_yaw" to NodeMotion(rotation = Quaternionf().rotationY(-turret.x * rad)),
            "gun_pitch" to NodeMotion(rotation = Quaternionf().rotationX(-turret.y * rad)),
        )
        val matrices = model.pose("release", time, angles, nodeMotion = turretMotion)
        draw(model, "release", time, pose, buffers, light, matrices = matrices)
    }

    fun pelicanExhausts(tilt: Float): List<Pair<Vec3, Vec3>> {
        val model = models["pelican_delivery"] ?: return emptyList()
        val angle = tilt * net.minecraft.util.Mth.DEG_TO_RAD
        return model.exhausts.map { nozzle ->
            val mount = model.nodes[nozzle.node].t
            val outlet = Vec3(nozzle.origin.x.toDouble(), nozzle.origin.y.toDouble(), nozzle.origin.z.toDouble())
                .xRot(-angle).add(mount.x.toDouble(), mount.y.toDouble(), mount.z.toDouble())
            val axis = Vec3(nozzle.axis.x.toDouble(), nozzle.axis.y.toDouble(), nozzle.axis.z.toDouble()).xRot(-angle)
            outlet to axis
        }
    }
    fun nozzles(machine:com.example.sbwhelldiver.survival.MachineDeployment)=models[machine.id+"_container"]?.nozzles.orEmpty()
    fun draw(name:String,animation:String,time:Float,p:PoseStack,b:MultiBufferSource,light:Int,distanceSquared:Double=0.0, nodeYOffsets:Map<String,Float> = emptyMap(), hiddenNodeNames:Set<String> = emptySet(), armedGlow: Boolean = false, blockEntity: Boolean = false) {
        val selected=if(ModelLod.reduced(distanceSquared))name+"_lod" else name
        val model=models[selected]?:models[name]?:return
        draw(model,animation,time,p,b,light,nodeYOffsets, hiddenNodes = model.nodes.indices.filter { model.nodes[it].name in hiddenNodeNames }.toSet(),
            armedGlow = armedGlow, blockEntity = blockEntity)
    }

    fun drawFrv(pose: PoseStack, buffers: MultiBufferSource, light: Int, suspension: Map<String, NodeMotion>,
                reloadTime: Float, feedTime: Float, rounds: Int, magazinePresent: Boolean, flatWheels: Set<String>, lightsOn: Boolean,
                flamer: Boolean = false, supply: com.example.sbwhelldiver.entity.FrvEntity? = null, partial: Float = 0f,
                hands: ((String) -> Matrix4f?) -> Unit) {
        val model = models[if (flamer) "frv_flamer" else if (supply == null) "frv" else "frv_supply"] ?: return
        val motion = suspension.toMutableMap()
        val nodes = model.nodesByName
        for (side in listOf("l", "r")) for (axle in listOf("f", "b")) {
            val corner = side + "_" + axle
            val arm = nodes[corner + "_lower_wishbone"] ?: continue
            val upper = nodes[corner + "_upper_shocks"] ?: continue
            val lower = nodes[corner + "_lower_shocks"] ?: continue
            if (corner + "_spring" !in nodes) continue
            val armRotation = suspension[arm.name]?.rotation ?: continue
            val lowerEye = Vector3f(lower.t).sub(arm.t).rotate(armRotation).add(arm.t)
            val restAxis = Vector3f(lower.t).sub(upper.t)
            val movedAxis = Vector3f(lowerEye).sub(upper.t)
            val ratio = movedAxis.length() / restAxis.length()
            restAxis.normalize()
            movedAxis.normalize()
            val tilt = Quaternionf().rotationTo(restAxis, movedAxis)
            val frame = Quaternionf().rotationTo(Vector3f(0f, 1f, 0f), restAxis)
            // Stretch only along the strut so the coil stays closed and both eyes stay attached.
            val stretch = Matrix4f().rotate(frame).scale(1f, ratio, 1f).rotate(Quaternionf(frame).invert())
            val strut = NodeMotion(rotation = tilt, axialStretch = stretch)
            motion[upper.name] = strut
            motion[lower.name] = strut.copy(translation = Vector3f(lowerEye).sub(lower.t))
            motion[corner + "_spring"] = strut
        }
        val restockTime = if (supply == null || supply.refillAt < 0L) 2f
            else ((27L - (supply.refillAt - supply.level().gameTime)).toFloat() + partial) / 20f
        val clip = when {
            supply != null && restockTime < 1.317f -> "restock"
            reloadTime >= 0f -> "reload"
            else -> ""
        }
        val clipTime = if (supply == null) reloadTime else restockTime
        val hiddenParts = model.nodes.indices.filterTo(mutableSetOf()) { index ->
            val name = model.nodes[index].name
            // Nodes 1–6 are cartridges. The remaining nodes deform the sleeve.
            val link = name.removePrefix("frv_belt_link_").toIntOrNull()
            name in flatWheels || (name == "attach_mag" || link != null) && !magazinePresent ||
                (link != null && link in 1..6 && link > rounds)
        }
        if (supply != null) {
            fun hide(name: String) { hiddenParts.add(model.nodeIndices.getValue(name)) }
            val count = supply.cases
            if (count == 0) hide("supply_1")
            if (count < 2 || restockTime < .74f) hide("supply_2")
            for (bar in listOf("gauge_scale", "gauge_red")) {
                if (count == 0 || (bar == "gauge_red") != (count < 4)) hide(bar)
                else motion[bar] = NodeMotion(axialStretch = Matrix4f().scale(count / 8f, 1f, 1f))
            }
        }
        val matrices = model.pose(clip, clipTime, overlay = "feed".takeIf { reloadTime < 0f && feedTime >= 0f },
            overlayTime = feedTime, nodeMotion = motion) { true }
        draw(model, clip, clipTime, pose, buffers, light, hiddenNodes = hiddenParts, matrices = matrices,
            armedGlow = lightsOn)
        if (flatWheels.isNotEmpty()) {
            val rims = models.getValue("frv_bare_rims")
            val hiddenRims = rims.nodes.indices.filterTo(mutableSetOf()) { rims.nodes[it].name !in flatWheels }
            val rimMatrices = rims.nodes.map { matrices[model.nodeIndices.getValue(it.name)] }
            draw(rims, "", 0f, pose, buffers, light, matrices = rimMatrices, hiddenNodes = hiddenRims)
        }
        if (magazinePresent) model.feedSkin?.draw(pose.last(), buffers, light, model.surfaceTypes,
            matrices, model.nodeIndices.getValue("attach_mag"), hiddenParts, reloadTime >= 0f || feedTime >= 0f)
        hands { name -> model.nodeIndices[name]?.let(matrices::get) }
    }

    fun drawNode(name: String, node: String, pose: PoseStack, buffers: MultiBufferSource, light: Int, trackU: Float = 0f, armedGlow: Boolean = false) {
        val model = models[name] ?: return
        val index = model.nodes.indexOfFirst { it.name == node }
        if (index < 0) return
        draw(model, "", 0f, pose, buffers, light, onlyNode = index, trackU = trackU, armedGlow = armedGlow)
    }

    fun applyNodePose(name: String, node: String, animation: String, time: Float, pose: PoseStack) {
        val model = models[name] ?: return
        val index = model.nodes.indexOfFirst { it.name == node }
        if (index < 0) return
        val transform = Matrix4f(model.pose(animation, time)[index]).mul(Matrix4f(model.pose("", 0f)[index]).invert())
        val offset = transform.getTranslation(Vector3f())
        val scale = transform.getScale(Vector3f())
        pose.translate(offset.x.toDouble(), offset.y.toDouble(), offset.z.toDouble())
        pose.mulPose(transform.getUnnormalizedRotation(Quaternionf()))
        pose.scale(scale.x, scale.y, scale.z)
    }

    private val spareNode = Regex("mags_[lr]_0[1-4]_scale")
    private val c4AmmoNode = Regex("ammo_box_0[1-6]")

    data class GuardDogPackPose(val socket: Matrix4f, val magazine: Matrix4f?, val loader: Matrix4f?)
    internal var guardDogEngineObserver: ((String, Matrix4f) -> Unit)? = null
    internal var guardDogMuzzleObserver: ((Boolean, Vector3f) -> Unit)? = null

    internal fun guardDogModel(laser: Boolean, stun: Boolean, flame: Boolean, gas: Boolean = false) = when {
        gas -> "gas_guard_dog"
        flame -> "flame_guard_dog"
        stun -> "stun_guard_dog"
        laser -> "laser_guard_dog"
        else -> "guard_dog"
    }

    /** Muzzle in the gun node's authored local space, including its animated parents. */
    internal fun guardDogMuzzle(laser: Boolean, time: Float, stun: Boolean = false, flame: Boolean = false, gas: Boolean = false): Vector3f? {
        val model = models[guardDogModel(laser, stun, flame, gas)] ?: return null
        val gun = model.nodes.indexOfFirst { it.name == "gun_mount" }
        if (gun < 0) return null
        val bind = model.pose("", 0f)[gun]
        val marker = if (gas) com.example.sbwhelldiver.entity.GuardDogEntity.GAS_MUZZLE.toVector3f() else if (flame) com.example.sbwhelldiver.entity.GuardDogEntity.FLAME_MUZZLE.toVector3f() else if (stun) Vector3f(-0.0042053589005740626f / 16, -3.877977775969399f / 16, -9.98510232604056f / 16) else if (laser) Vector3f(-.003942f / 16, -4.602679f / 16, -4.998472f / 16)
            else Vector3f(0f, -3.399575f / 16, -5.55529f / 16)
        Matrix4f(bind).invert().transformPosition(marker)
        return model.pose("flight", time % (if (laser || stun || flame || gas) .15f else .4f))[gun].transformPosition(marker)
    }

    private fun guardDogMesh(name: String, reducedModel: Boolean): Model? =
        if (reducedModel) models[name + "_lod"] ?: models[name]
        else models[name]

    fun drawGuardDogPack(animation: String, time: Float, socketTime: Float, p: PoseStack, b: MultiBufferSource, light: Int,
        spares: Int, reload: String?, reloadTime: Float, magazineInTransit: Boolean, laser: Boolean = false, stun: Boolean = false, flame: Boolean = false, gas: Boolean = false, reducedModel: Boolean = false): GuardDogPackPose? {
        val model = guardDogMesh(guardDogModel(laser, stun, flame, gas) + "_backpack", reducedModel) ?: return null
        if (flame || gas) {
            val transforms = model.pose(animation, time, overlay = reload, overlayTime = reloadTime) {
                it.startsWith("feed_arm_") || it.startsWith("piston_") || it.startsWith("sleeve_")
            }.toMutableList()
            val hidden = mutableSetOf<Int>()
            val variant = if (gas) GuardDogConfigs.Variant.GAS else GuardDogConfigs.Variant.FLAME
            val capacity = GuardDogConfigs.reserveCapacity(variant)
            val consumed = reload != null && reloadTime >= com.example.sbwhelldiver.entity.GuardDogEntity.FLAME_REFILL_TICK / 20f
            val spent = capacity - (spares - if (consumed) 1 else 0).coerceIn(0, capacity)
            for (side in listOf("r", "l")) {
                val first = if (side == "r") 1 else 0
                val sideCapacity = (capacity + first) / 2
                val spentFraction = if (sideCapacity == 0) 1f else ((spent + first) / 2).toFloat() / sideCapacity
                val index = model.nodes.indexOfFirst { it.name == "fuel_gauge_$side" }
                if (index < 0) continue
                // The animated mesh is a grey cover over the coloured tank stripe.
                // Cover the spent portion from the top; leave remaining fuel coloured below.
                if (spentFraction == 0f) hidden.add(index)
                else {
                    val height = model.meshCenter(index).y * 2f
                    transforms[index] = Matrix4f(transforms[index])
                        .translate(0f, height * (1f - spentFraction), 0f).scale(1f, spentFraction, 1f)
                }
            }
            draw(model, animation, time, p, b, light, matrices = transforms, hiddenNodes = hidden)
            val socket = model.nodes.indexOfFirst { it.name == "drone_attach" }
            return GuardDogPackPose(model.pose(animation, socketTime)[socket], null, null)
        }
        if (laser || stun) {
            val transforms = model.pose(animation, time)
            draw(model, animation, time, p, b, light, matrices = transforms)
            val socket = model.nodes.indexOfFirst { it.name == "drone_attach" }
            return GuardDogPackPose(model.pose(animation, socketTime)[socket], null, null)
        }
        val side = reload?.lastOrNull()
        // At the bottom of the native carrier stroke, slot 1 coincides with
        // slot 2 at rest. Reindex there so the remaining magazines rise together.
        val reindex = side != null && reloadTime >= .6f
        val transforms = model.pose(animation, time, overlay = reload, overlayTime = reloadTime) {
            it.startsWith("loading_") || reindex && it == "mags_${side}_boss"
        }
        fun index(name: String) = model.nodes.indexOfFirst { it.name == name }
        val spent = 8 - spares
        val hidden = mutableSetOf<Int>()
        for (bank in listOf('r', 'l')) {
            val count = 4 - (if (bank == 'r') (spent + 1) / 2 else spent / 2)
            val consumed = bank == side && reindex
            for (slot in 1..4) {
                if (slot > count - (if (consumed) 1 else 0)
                    || slot == 1 && bank == side && magazineInTransit && !reindex) {
                    hidden += index("mags_${bank}_0${slot}_scale")
                }
            }
        }
        var transfer: Matrix4f? = null
        var carrier: Matrix4f? = null
        if (magazineInTransit && side != null) {
            val drone = models["guard_dog"]!!
            val magazine = drone.nodes.indexOfFirst { it.name == "gun_magazine" }
            val spare = index("mags_${side}_01_scale")
            val arm = index("loading_${side}_arm_03")
            // Both meshes have the same shape but different pivots and local axes.
            // Match their actual geometry before hiding the magazine in the rack.
            transfer = Matrix4f(model.pose(animation, time)[spare])
                .translate(model.meshCenter(spare)).rotateX(-org.joml.Math.PI.toFloat() / 2f)
                .translate(Vector3f(drone.meshCenter(magazine)).negate())
            // The arm's origin is its hinge, not the grip. Retain the pickup offset
            // and follow only the arm's subsequent motion instead of lifting to its origin.
            val gripAtPickup = model.pose(animation, time, overlay = reload, overlayTime = .30f) {
                it.startsWith("loading_")
            }[arm]
            carrier = Matrix4f(transforms[arm]).mul(Matrix4f(gripAtPickup).invert()).mul(transfer)
        }
        draw(model, animation, time, p, b, light, matrices = transforms, hiddenNodes = hidden)
        val socket = index("drone_attach")
        return GuardDogPackPose(if (socketTime == time) transforms[socket] else model.pose(animation, socketTime)[socket],
            transfer, carrier)
    }

    fun drawGuardDog(animation: String, time: Float, p: PoseStack, b: MultiBufferSource, light: Int,
        enginePitch: (left: Boolean) -> Float, overlay: String? = null, overlayTime: Float = 0f,
        hideMagazine: Boolean = false, laser: Boolean = false, stun: Boolean = false, flame: Boolean = false, gas: Boolean = false, motion: Vector3f? = null, spin: Float? = null,
        reducedModel: Boolean = false, jet: (Matrix4f, Vector3f, Vector3f) -> Unit): Matrix4f? {
        val model = guardDogMesh(guardDogModel(laser, stun, flame, gas), reducedModel) ?: return null
        val engineOffsets = (if (laser || stun || flame || gas) emptyList() else model.exhausts).mapNotNull {
            val radians = enginePitch(model.nodes[it.node].t.x < 0f)
            if (radians == 0f) null else it.node to radians
        }.toMap()
        val transforms = model.pose(animation, time, engineOffsets, overlay, overlayTime,
            if (laser || stun || flame || gas) motion else null, if (laser || stun || flame || gas) spin else null) {
            it == "hinge" || it == "swing_arm" || it == "gun_mount"
        }
        val mag = model.nodes.indexOfFirst { it.name == "gun_magazine" }
        val gun = model.nodes.indexOfFirst { it.name == "gun_mount" }
        if (gun >= 0 && guardDogMuzzleObserver != null) {
            val marker = if (gas) com.example.sbwhelldiver.entity.GuardDogEntity.GAS_MUZZLE.toVector3f() else if (flame) com.example.sbwhelldiver.entity.GuardDogEntity.FLAME_MUZZLE.toVector3f() else if (stun) Vector3f(-0.0042053589005740626f / 16, -3.877977775969399f / 16, -9.98510232604056f / 16) else if (laser) Vector3f(-.003942f / 16, -4.602679f / 16, -4.998472f / 16)
                else Vector3f(0f, -3.399575f / 16, -5.55529f / 16)
            Matrix4f(model.pose("", 0f)[gun]).invert().transformPosition(marker)
            transforms[gun].transformPosition(marker)
            p.last().pose().transformPosition(marker)
            guardDogMuzzleObserver?.invoke(laser, marker)
        }
        draw(model, animation, time, p, b, light, matrices = transforms, hiddenNodes = if (hideMagazine) setOf(mag) else emptySet())
        for (exhaust in model.exhausts) {
            if ((laser || stun || flame || gas) && animation == "flight") guardDogEngineObserver?.invoke(model.nodes[exhaust.node].name, transforms[exhaust.node])
            jet(transforms[exhaust.node], exhaust.origin, exhaust.axis)
        }
        return if (mag >= 0) transforms[mag] else null
    }

    fun drawGuardDogMagazine(transform: Matrix4f, p: PoseStack, b: MultiBufferSource, light: Int) {
        val model = models["guard_dog"] ?: return
        val mag = model.nodes.indexOfFirst { it.name == "gun_magazine" }
        val matrices = List(model.nodes.size) { transform }
        draw(model, "", 0f, p, b, light, matrices = matrices, onlyNode = mag)
    }

    fun drawContainerItem(name:String,p:PoseStack,b:MultiBufferSource,light:Int) {
        drawModelItem(name+"_container",p,b,light)
    }
    fun drawModelItem(name:String,p:PoseStack,b:MultiBufferSource,light:Int) {
        val model=models[name]?:return
        val (center,scale)=model.itemFit
        p.pushPose();p.translate(.5,.5,.5);p.scale(scale,scale,scale);p.translate(-center.x,-center.y,-center.z)
        draw(model,"deploy",0f,p,b,light);p.popPose()
    }
    private fun draw(model:Model,animation:String,time:Float,p:PoseStack,b:MultiBufferSource,light:Int,nodeYOffsets:Map<String,Float> = emptyMap(),
        matrices: List<Matrix4f> = if (model.batches.any { it.node >= 0 }) model.pose(animation, time) else emptyList(),
        hiddenNodes: Set<Int> = emptySet(), onlyNode: Int? = null, armedGlow: Boolean = false, blockEntity: Boolean = false, trackU: Float = 0f) {
        val surfaceTypes = if (blockEntity) model.blockEntitySurfaceTypes else model.surfaceTypes
        val position=Vector3f();val normal=Vector3f();val pose=p.last()
        val positions=arrayOfNulls<Matrix4f>(model.nodes.size)
        val normalsByNode=arrayOfNulls<Matrix3f>(model.nodes.size)
        var currentType:RenderType?=null
        var consumer:com.mojang.blaze3d.vertex.VertexConsumer?=null
        var bulk:PackedEntityVertices?=null
        for(batch in model.batches) {
            if (batch.node in hiddenNodes || onlyNode != null && batch.node != onlyNode) continue
            if (batch.glow && !armedGlow && model.nodes.getOrNull(batch.node)?.name?.endsWith("_armed_light") == true) continue
            val matrix:Matrix4f
            val normals:Matrix3f
            if(batch.node>=0) {
                if(positions[batch.node]==null) {
                    val transform=Matrix4f(pose.pose())
                    nodeYOffsets[model.nodes[batch.node].name]?.let { transform.translate(0f,it,0f) }
                    positions[batch.node]=transform.mul(matrices[batch.node])
                    normalsByNode[batch.node]=Matrix3f(pose.normal()).mul(Matrix3f(matrices[batch.node]).invert().transpose())
                }
                matrix=positions[batch.node]!!;normals=normalsByNode[batch.node]!!
            } else {matrix=pose.pose();normals=pose.normal()}
                val type=if(batch.glow)model.glowTypes[batch.material]else surfaceTypes[batch.material]
                if(type!==currentType) {
                    bulk?.flush()
                    currentType=type
                    consumer=b.getBuffer(type)
                    bulk=PackedEntityVertices.create(consumer)
                }
                val vc=consumer!!;val data=batch.vertices
                val packedLight=if(batch.glow)LightTexture.FULL_BRIGHT else light
                if(PlanarMeshQuads.ENABLED && trackU == 0f) {
                    batch.geometry.draw(matrix,normals,vc,bulk,packedLight,OverlayTexture.NO_OVERLAY)
                    continue
                }
                var k=0
                while(k<data.size) {
                    normal.set(data[k+5],data[k+6],data[k+7]).mul(normals).normalize()
                    val packedNormal=PackedEntityVertices.packNormal(normal.x,normal.y,normal.z)
                    for(j in 0..3) {
                        val n=k+j*8;position.set(data[n],data[n+1],data[n+2]).mulPosition(matrix)
                        val u = data[n+3] + if (data[n+4] > .54f) trackU else 0f
                        if(bulk!=null)bulk.vertexPackedNormal(position.x,position.y,position.z,-1,u,data[n+4],OverlayTexture.NO_OVERLAY,packedLight,packedNormal)
                        else vc.vertex(position.x,position.y,position.z,1f,1f,1f,1f,u,data[n+4],OverlayTexture.NO_OVERLAY,packedLight,normal.x,normal.y,normal.z)
                    };k+=32
                }
        }
        bulk?.flush()
    }
    fun faceCounts(name:String):Pair<Int,Int>?=models[name]?.let{it.sourceFaceCount to it.batches.sumOf{batch->batch.vertices.size/32}}
    fun transformCounts(name:String):Pair<Int,Int>?=models[name]?.let { model ->
        model.batches.sumOf { it.geometry.sourceVertices() } to model.batches.sumOf { it.geometry.uniquePositions() }
    }
    fun batchCount(name:String)=models[name]?.batches?.size?:0
    fun glowFaceCount(name:String)=models[name]?.batches?.filter{it.glow}?.sumOf{it.vertices.size/32}?:0
}
