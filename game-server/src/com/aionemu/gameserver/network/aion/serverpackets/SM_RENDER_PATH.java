package com.aionemu.gameserver.network.aion.serverpackets;

import java.util.List;

import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * Sends a list of 3D vertices to the client for debug rendering (gated by the client CVar {@code g_server_polygon}).
 * <ul>
 * <li>{@code isPolygon = false} (path mode): sets {@code g_server_polygon = 1} and renders line segments between sent vertices, connected by spheres.</li>
 * <li>{@code isPolygon = true} (polygon mode): renders a triangle fan from the first vertex on a flat plane at {@code player.z + 1.0}, ignoring the
 * vertices' {@code z} values. Does not enable {@code g_server_polygon} automatically, so nothing renders unless it is already enabled.</li>
 * </ul>
 */
public class SM_RENDER_PATH extends AionServerPacket {

	private final boolean isPolygon;
	private final List<Vector3f> vertices;

	public SM_RENDER_PATH(List<Vector3f> vertices) {
		this(false, vertices);
	}

	public SM_RENDER_PATH(boolean isPolygon, List<Vector3f> vertices) {
		this.isPolygon = isPolygon;
		this.vertices = vertices;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeC(isPolygon ? 1 : 0);
		writeH(vertices.size());
		for (Vector3f vertex : vertices) {
			writeF(vertex.getX());
			writeF(vertex.getY());
			writeF(vertex.getZ()); // ignored if isPolygon is true
		}
	}
}
