package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.entity.BastionEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.world.phys.Vec3
import kotlin.math.roundToInt

internal object BastionHud {
    private val gears = listOf("R","N","D","1","2")
    private const val RED = 0xeaff4440.toInt()
    private const val WHITE = 0xfffafafa.toInt()
    private const val INK = 0xff14171b.toInt()
    private const val SILVER = 0xbdd7dadc.toInt()

    fun draw(g: GuiGraphics, drive: com.example.sbwhelldiver.entity.VehicleDrive?, seat: Int, w: Int, h: Int, partial: Float,
             walker: com.example.sbwhelldiver.entity.PatriotEntity? = null) {
        if (seat !in 0..1) return
        val font = Minecraft.getInstance().font
        val pose = g.pose()
        pose.pushPose()
        pose.translate(w * .5, if (seat == 0) h.toDouble() else h * .5, 0.0)
        val seatScale = if (seat == 0) 1.20f else 1.10f
        val scale = .425f * seatScale * minOf(w / 300f, (h / 280f).coerceIn(.85f,1.35f))
        pose.scale(scale,scale,1f)
        fun text(value: String, x: Int, y: Int, size: Float, color: Int = WHITE, align: Int = 0) {
            pose.pushPose()
            pose.translate(x.toDouble(), y.toDouble(), 0.0)
            pose.scale(size,size,1f)
            g.drawString(font,value,when (align) { -1 -> 0; 1 -> -font.width(value); else -> -font.width(value)/2 },0,color,false)
            pose.popPose()
        }
        fun vertical(side: Int, fill: Float, warning: Boolean, value: String, count: Int) {
            val x = side*93
            val color = if (warning) RED else SILVER
            val edge = x-side*6
            g.fill(x-4,-50,x+4,50,0x4705090c)
            g.fill(edge-1,-55,edge+1,55,color)
            for (y in intArrayOf(-55,53)) g.fill(x-7,y,x+7,y+2,color)
            if (fill>0f) g.fill(x-3,50-(100*fill).roundToInt(),x+3,50,color)
            text(value,x,59,1.02f,color)
            if (count == -1) {
                val cx = x - 21
                g.fill(cx-1,-8,cx+1,-6,color)
                g.fill(cx-2,-6,cx+2,8,color)
                g.fill(cx-4,3,cx-2,8,color)
                g.fill(cx+2,3,cx+4,8,color)
            }
            if (count == 0) {
                for (j in -2..2) {
                    val half = 7 - 2 * kotlin.math.abs(j)
                    g.fill(x-21-half,j*3-1,x-21+half,j*3+1,color)
                }
            }
            for (i in 0 until count) {
                val bx = x + side*(16+i*6)
                g.fill(bx-2,-3,bx+2,7,color)
                g.fill(bx-1,-6,bx+1,-3,color)
                g.fill(bx-2,8,bx+2,9,color)
            }
        }
        if (walker != null) {
            val missiles = if (walker.limb(0)>0) walker.rockets else 0
            val rounds = if (walker.limb(1)>0) walker.rounds else 0
            vertical(-1, missiles/walker.leftCapacity.toFloat(), missiles*4 < walker.leftCapacity, if (walker.limb(0)>0) missiles.toString() else "×", if (walker.emancipator) 1 else -1)
            vertical(1, rounds/walker.rightCapacity.toFloat(), rounds*4 < walker.rightCapacity, if (walker.limb(1)>0) "%,d".format(java.util.Locale.ROOT, rounds) else "×", if (walker.emancipator) 1 else 3)
            pose.popPose()
            return
        }
        requireNotNull(drive)
        if (seat == 0) {
            val tank = drive.vehicle as? BastionEntity
            if (tank != null && tank.storm) {
                pose.pushPose()
                pose.translate(0.0, -h * .5 / scale, 0.0)
                vertical(-1,tank.smokes/20f,tank.smokes<5,tank.smokes.toString(),0)
                pose.popPose()
            }
            g.fillGradient(-112,-61,112,-4,0x3406090d,0x9a06090d.toInt())
            for (y in intArrayOf(-61,-5)) g.fill(-112,y,112,y+1,SILVER)
            fun cap(left: Int, right: Int) {
                g.fill(left+1,-57,right-1,-44,WHITE)
                g.fill(left,-56,right,-45,WHITE)
            }
            cap(-95,-64)
            text("CTRL",-80,-54,.86f,INK)
            cap(65,80)
            for (i in 0..4) {
                g.fill(72-i,-55+i,73+i,-54+i,INK)
                if (i>=2) g.fill(74-i,-55+i,71+i,-54+i,WHITE)
            }
            g.fill(70,-51,75,-46,INK)
            g.fill(71,-51,74,-47,WHITE)
            for ((i,name) in gears.withIndex()) {
                val selected = i == drive.displaySelector
                text(name,(i-2)*23,if (selected) -57 else -55,if (selected) 1.65f else 1.12f,
                    if (selected) WHITE else if (i == 1) SILVER else 0xe6ffffff.toInt())
            }
            fun gauge(x: Int, fraction: Float) {
                g.fill(x,-25,x+65,-18,WHITE)
                g.fill(x+1,-24,x+64,-19,INK)
                val end = (63*fraction.coerceIn(0f,1f)).roundToInt()
                if (end>0) g.fill(x+1,-24,x+1+end,-19,0xff98999a.toInt())
                for (i in 1..3) g.fill(x+16*i,-22,x+16*i+1,-19,WHITE)
            }
            val actual = if (drive.gearIndex < 2) gears[drive.gearIndex] else (drive.gearIndex-1).toString()
            text(actual,-100,-40,1.42f,WHITE,-1)
            gauge(-101,drive.rpm/5000f)
            gauge(36,drive.liters/60f)
            text(drive.rpm.roundToInt().toString(),-101,-16,1f,WHITE,-1)
            text("RPM",-36,-16,.95f,WHITE,1)
            text((drive.vehicle.deltaMovement.horizontalDistance()*72).roundToInt().toString(),0,-35,1.55f)
            text("KMH",0,-16,1f)
            text("${drive.liters.roundToInt()} L",101,-16,1f,WHITE,1)
        } else {
            val tank = drive.vehicle as BastionEntity
            if (tank.storm) {
                val warn = tank.beltReloading || tank.belt < 75
                vertical(-1,tank.beltFill(partial),warn,"%,d".format(java.util.Locale.ROOT,tank.belts*300),3)
                vertical(1,tank.missiles/20f,tank.missiles<5,tank.missiles.toString(),1)
                text("${tank.belt}/300",0,31,1.25f,if (warn) RED else WHITE)
            } else {
                vertical(-1,tank.reloadFraction(partial),!tank.loaded,"${if(tank.loaded) 1 else 0}/${tank.reserve}",1)
                vertical(1,tank.rounds/2000f,tank.rounds<500,"%,d".format(java.util.Locale.ROOT,tank.rounds),3)
            }
        }
        pose.popPose()
    }

    fun aim(tank: BastionEntity,t: Float): Vec3 {
        val start = tank.muzzle(t)
        val end = start.add(tank.bore(t).scale(256.0))
        return tank.level().clip(net.minecraft.world.level.ClipContext(start,end,
            net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,tank)).location
    }
}
