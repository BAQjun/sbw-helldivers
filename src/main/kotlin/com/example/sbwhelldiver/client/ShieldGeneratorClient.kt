package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.item.ShieldPackCharge
import com.example.sbwhelldiver.entity.ShieldGeneratorEntity
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.ShaderInstance
import org.joml.Matrix4f
import com.example.sbwhelldiver.entity.AbstractHellpodEntity.Phase
import com.atsuishio.superbwarfare.client.animation.AnimationPlayType
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.world.phys.Vec3
import java.util.WeakHashMap
import kotlin.math.*

object ShieldGeneratorClient {
    private class State{var loop=false;var broken=false}
    private val states=WeakHashMap<ShieldGeneratorEntity,State>()
    var renderedFrames=0;private set
    var renderedImpactFrames=0;private set
    fun update(g:ShieldGeneratorEntity){
        val s=states.getOrPut(g){State()}
        if(g.shieldOnline && !s.loop){SoundTimeline.schedule(g,"animation.shield.maintain");s.loop=true}
        if(!g.shieldOnline && s.loop){SoundTimeline.stopMatching(g){it=="sfx_shield_maintain"};s.loop=false}
        if(g.shieldBroken && !s.broken){
            if(g.brokenAt>=0 && g.level().gameTime-g.brokenAt<20)SoundTimeline.schedule(g,"animation.shield.break")
            g.getAnimationInstance()?.context?.let {ctx->ctx.stopAnimation("animation.helldiver.deployed",0);ctx.playAnimation("animation.shield.broken",AnimationPlayType.PLAY_ONCE_HOLD,0)}
            s.broken=true
        }
        if(g.phase==Phase.RETRACTING)g.getAnimationInstance()?.context?.stopAnimation("animation.shield.broken",0)
    }
    fun visiblePersonalShield(entity: Entity): Boolean {
        val player = entity as? Player ?: return false
        if (DirectionalShieldVisual.visible(player)) return true
        val stack = ShieldPackCharge.equipped(player) ?: return false
        val state = ShieldPackCharge.read(stack)
        val now = player.level().gameTime
        return state.health(now) > 0f || state.brokenAt?.let { now - it in 0L..11L } == true
    }

    private class Shell(private val lat: Int, private val lon: Int) {
        private val points = Array(lat + 1) { y ->
            val a = PI * y / lat
            Array(lon + 1) { x ->
                val b = 2 * PI * x / lon
                Vec3(sin(a) * cos(b), cos(a), sin(a) * sin(b))
            }
        }

        fun draw(matrix: Matrix4f, buffers: MultiBufferSource, center: Vec3, radius: Double) {
            val out = buffers.getBuffer(ShieldRenderTypes.ENERGY)
            fun vertex(y: Int, x: Int) {
                val unit = points[y][x]
                out.vertex(matrix, (center.x + unit.x * radius).toFloat(),
                    (center.y + unit.y * radius).toFloat(), (center.z + unit.z * radius).toFloat())
                    .color(1f, 1f, 1f, 1f).uv(x.toFloat() / lon, y.toFloat() / lat).endVertex()
            }
            for (y in 0 until lat) for (x in 0 until lon) {
                vertex(y, x)
                vertex(y + 1, x)
                vertex(y + 1, x + 1)
                vertex(y, x + 1)
            }
        }
    }

    private val relayShell = Shell(32, 96)
    private val personalShell = Shell(16, 36)

    private fun uniforms(shader: ShaderInstance, center: Vec3, radius: Double, now: Double,
                         strength: Float, breakFlash: Float, mode: Float) {
        shader.getUniform("ShieldCenter")?.set(center.x.toFloat(), center.y.toFloat(), center.z.toFloat())
        shader.getUniform("ShieldRadius")?.set(radius.toFloat())
        shader.getUniform("Strength")?.set(strength)
        shader.getUniform("EffectTime")?.set((now / 20 % 1000).toFloat())
        shader.getUniform("BreakFlash")?.set(breakFlash)
        shader.getUniform("ViewVector")?.set(-center.x.toFloat(), -center.y.toFloat(), -center.z.toFloat())
        shader.getUniform("EffectMode")?.set(mode)
    }

    /** Each sphere and beam is flushed immediately with its own uniforms.
     * Deferring a shared material would apply beam mode to the shield sphere. */
    fun renderScene(partial:Float,camera:Vec3,pose:PoseStack,buffers:net.minecraft.client.renderer.MultiBufferSource,flush:Runnable){
        val mc=Minecraft.getInstance();val level=mc.level ?: return;val shader=ShieldRenderTypes.shader() ?: return
        val matrix=pose.last().pose()
        for(g in level.entitiesForRendering().filterIsInstance<ShieldGeneratorEntity>()){
            val now=level.gameTime+partial.toDouble();val brokenAge=if(g.brokenAt>=0)now-g.brokenAt else 1000.0
            val formation=if(g.phase==Phase.ACTIVE)(g.phaseAge+partial)/12.0 else 1.0
            val fading=when{g.shieldBroken -> (1-brokenAge/12).coerceIn(0.0,1.0);g.phase==Phase.RETRACTING -> (1-(g.phaseAge+partial)/12.0).coerceIn(0.0,1.0);g.phase==Phase.ACTIVE&&!g.isWreck -> 1.0;else -> 0.0}
            if(fading<=0 || g.distanceToSqr(camera.x,camera.y,camera.z)>192.0*192)continue
            val f=formation.coerceIn(0.0,1.0);val radius=ShieldGeneratorEntity.RADIUS*(f*f*(3-2*f)).coerceAtLeast(.015)*(if(g.phase==Phase.RETRACTING)max(.4,fading) else 1.0)
            val center=g.shieldCenter(partial).subtract(camera);val view=center.scale(-1.0)
            uniforms(shader, center, radius, now, fading.toFloat(),
                if (g.shieldBroken) exp(-brokenAge * .35).toFloat() else 0f, 0f)
            val hits=g.shieldHits.getList("hits",10);var liveHits=0
            repeat(8){i->
                val hit=hits.getOrNull(i) as? net.minecraft.nbt.CompoundTag;val age=if(hit==null)100.0 else (now-hit.getLong("time"))/20
                val n=hit?.let {Vec3(it.getDouble("x"),it.getDouble("y"),it.getDouble("z")).normalize()} ?: Vec3.ZERO
                if(age in 0.0..1.2)liveHits++
                shader.getUniform("Hit$i")?.set(n.x.toFloat(),n.y.toFloat(),n.z.toFloat(),age.toFloat())
            }
            relayShell.draw(matrix, buffers, center, radius)
            flush.run()
            if(g.shieldOnline){
                shader.getUniform("EffectMode")?.set(1f);val beam=buffers.getBuffer(ShieldRenderTypes.ENERGY)
                val start=g.emitter(partial).subtract(camera);val end=center.add(0.0,radius,0.0)
                // One camera-facing core and halo, rather than bright seams on a polygon tube.
                var right=Vec3(view.z,0.0,-view.x).normalize();if(right.lengthSqr()<.1)right=Vec3(1.0,0.0,0.0)
                fun beamLayer(base:Double,top:Double,opacity:Float){
                    val p=arrayOf(start.subtract(right.scale(base)),end.subtract(right.scale(top)),end.add(right.scale(top)),start.add(right.scale(base)))
                    for(j in 0..3)beam.vertex(matrix,p[j].x.toFloat(),p[j].y.toFloat(),p[j].z.toFloat()).color(1f,1f,1f,opacity).uv(if(j<2)0f else 1f,if(j==1||j==2)1f else 0f).endVertex()
                }
                beamLayer(.16,.38,.25f);beamLayer(.04,.065,.95f);flush.run()
            }
            renderedFrames++;if(liveHits>0)renderedImpactFrames++
        }
        for (player in level.players()) {
            DirectionalShieldVisual.render(player, partial, camera, pose, buffers, shader, flush)
            val stack = ShieldPackCharge.equipped(player) ?: continue
            val center = ShieldPackCharge.center(player, partial).subtract(camera)
            if (center.lengthSqr() > 80.0 * 80.0) continue

            val state = ShieldPackCharge.read(stack)
            val now = level.gameTime + partial.toDouble()
            val brokenAge = state.brokenAt?.let { now - it }
            val health = state.health(level.gameTime)
            val strength = if (health > 0f) .86f else {
                if (brokenAge == null || brokenAge !in 0.0..<12.0) continue
                (.86 * (1.0 - brokenAge / 12.0)).toFloat()
            }
            val flash = if (health == 0f && brokenAge != null) exp(-brokenAge * .35).toFloat() else 0f
            val radius = ShieldPackCharge.RADIUS
            uniforms(shader, center, radius, now, strength, flash, 2f)
            val hit = state.impact
            val age = (now - state.hitAt) / 20.0
            shader.getUniform("Hit0")?.set(hit.x.toFloat(), hit.y.toFloat(), hit.z.toFloat(), age.toFloat())
            for (index in 1..7) shader.getUniform("Hit$index")?.set(0f, 0f, 0f, 100f)
            personalShell.draw(matrix, buffers, center, radius)
            flush.run()
        }
    }
}
