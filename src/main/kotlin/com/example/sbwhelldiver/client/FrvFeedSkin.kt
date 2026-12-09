package com.example.sbwhelldiver.client

import com.google.gson.JsonObject
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.OverlayTexture
import org.joml.Matrix3f
import org.joml.Matrix4f
import org.joml.Vector3f

/** Only faces spanning several feed bones require weighted deformation. */
internal class FrvFeedSkin(json: JsonObject) {
    private data class Influence(val bone: Int, val weight: Float, val local: Vector3f)
    private data class Point(val u: Float, val v: Float, val rest: Vector3f, val weights: List<Influence>)
    private val points = json.getAsJsonArray("vertices").map { raw ->
        val a = raw.asJsonArray
        Point(a[0].asFloat, a[1].asFloat, Vector3f(a[3].asFloat, a[4].asFloat, a[5].asFloat),
            a[2].asJsonArray.map {
                val w = it.asJsonArray
                Influence(w[0].asInt, w[1].asFloat, Vector3f(w[2].asFloat, w[3].asFloat, w[4].asFloat))
            })
    }
    private val groups = json.getAsJsonArray("faces").map { raw -> raw.asJsonArray.map { it.asInt } }
        .groupBy({ it[0] to it[1] }, { f -> IntArray(4) { f[minOf(it + 2, f.lastIndex)] } })
    private val scratch = Vector3f()
    private val normal = Vector3f()
    private val positions = Array(points.size) { points[it].rest.let(::Vector3f) }
    private fun faceNormal(face: IntArray) {
        val a = positions[face[0]]
        normal.set(positions[face[1]]).sub(a).cross(scratch.set(positions[face[2]]).sub(a))
        if (normal.lengthSquared() > 1e-15f) normal.normalize() else normal.set(0f, 1f, 0f)
    }
    private val restBatches = groups.mapValues { (_, faces) ->
        val data = FloatArray(faces.size * 32)
        var i = 0
        for (face in faces) {
            faceNormal(face)
            for (id in face) {
                val v = points[id]
                for (f in floatArrayOf(v.rest.x, v.rest.y, v.rest.z, v.u, v.v, normal.x, normal.y, normal.z))
                    data[i++] = f
            }
        }
        MachineVertexBatch(data)
    }
    fun draw(pose: PoseStack.Pose, buffers: MultiBufferSource, light: Int, materials: List<RenderType>,
             matrices: List<Matrix4f>, housing: Int, hidden: Set<Int>, animated: Boolean) {
        val overlay = OverlayTexture.NO_OVERLAY
        if (!animated) {
            val transform = Matrix4f(pose.pose()).mul(matrices[housing])
            val normals = Matrix3f(pose.normal()).mul(Matrix3f(matrices[housing]).invert().transpose())
            for ((key, batch) in restBatches) if (key.first !in hidden) {
                val out = buffers.getBuffer(materials[key.second])
                val packed = PackedEntityVertices.create(out)
                batch.draw(transform, normals, out, packed, light, overlay)
                packed?.flush()
            }
            return
        }
        for ((i, point) in points.withIndex()) {
            val dst = positions[i].zero()
            for (influence in point.weights) {
                matrices[influence.bone].transformPosition(influence.local, scratch)
                dst.fma(influence.weight, scratch)
            }
        }
        for ((key, faces) in groups) if (key.first !in hidden) {
            val out = buffers.getBuffer(materials[key.second])
            for (face in faces) {
                faceNormal(face)
                normal.mul(pose.normal()).normalize()
                for (id in face) {
                    val v = points[id]
                    pose.pose().transformPosition(positions[id], scratch)
                    out.vertex(scratch.x, scratch.y, scratch.z, 1f, 1f, 1f, 1f, v.u, v.v, overlay, light,
                        normal.x, normal.y, normal.z)
                }
            }
        }
    }
}
