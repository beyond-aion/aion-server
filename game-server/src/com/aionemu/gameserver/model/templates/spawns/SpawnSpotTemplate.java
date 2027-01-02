package com.aionemu.gameserver.model.templates.spawns;

import jakarta.xml.bind.Marshaller;
import jakarta.xml.bind.Unmarshaller;
import jakarta.xml.bind.annotation.*;

/**
 * @author xTz, Rolandas
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "SpawnSpotTemplate")
public class SpawnSpotTemplate {

	@XmlAttribute(name = "x", required = true)
	private float x;

	@XmlAttribute(name = "y", required = true)
	private float y;

	@XmlAttribute(name = "z", required = true)
	private float z;

	@XmlAttribute(name = "h", required = true)
	private byte h;

	@XmlAttribute(name = "static_id")
	private Integer staticId = 0;

	@XmlAttribute(name = "random_walk")
	private Integer randomWalk = 0;

	@XmlAttribute(name = "route")
	private String walkerId;

	@XmlAttribute(name = "walker_index")
	private Integer walkerIdx;

	@XmlAttribute(name = "anchor")
	private String anchor;

	@XmlAttribute(name = "state")
	private Integer state = 0;

	@XmlAttribute(name = "aerial_spawn")
	private Boolean aerialSpawn;

	@XmlElement(name = "temporary_spawn")
	private TemporarySpawn temporaySpawn;

	@XmlAttribute(name = "ai")
	private String ai;

	public SpawnSpotTemplate() {
	}

	private static final Integer ZERO = 0;

	void beforeMarshal(Marshaller marshaller) {
		if (ZERO.equals(staticId))
			staticId = null;
		if (ZERO.equals(randomWalk))
			randomWalk = null;
		if (ZERO.equals(state))
			state = null;
		if (Boolean.FALSE.equals(aerialSpawn))
			aerialSpawn = null;
		if (ZERO.equals(walkerIdx))
			walkerIdx = null;
	}

	void afterMarshal(Marshaller marshaller) {
		if (staticId == null)
			staticId = 0;
		if (randomWalk == null)
			randomWalk = 0;
		if (state == null)
			state = 0;
		if (aerialSpawn == null)
			aerialSpawn = false;
		if (walkerIdx == null)
			walkerIdx = 0;
	}

	void afterUnmarshal(Unmarshaller u, Object parent) {
		if (ai != null)
			ai = ai.intern();
		if (randomWalk != null && randomWalk > 0 && walkerId != null && !walkerId.isEmpty()) {
			String npc = parent instanceof Spawn spawn ? " for npc " + spawn.getNpcId() : "";
			throw new IllegalArgumentException(
				"Spawn spot" + npc + " at (" + x + ", " + y + ", " + z + ") cannot have both route \"" + walkerId + "\" and random_walk=" + randomWalk);
		}
	}

	public SpawnSpotTemplate(float x, float y, float z, byte h, int randomWalk, String walkerId, Integer walkerIndex) {
		this.x = x;
		this.y = y;
		this.z = z;
		this.h = h;
		if (randomWalk > 0)
			this.randomWalk = randomWalk;
		this.walkerId = walkerId;
		this.walkerIdx = walkerIndex;
	}

	public float getX() {
		return x;
	}

	public float getY() {
		return y;
	}

	public float getZ() {
		return z;
	}

	public byte getHeading() {
		return h;
	}

	public int getStaticId() {
		return staticId;
	}

	public void setStaticId(int staticId) {
		this.staticId = staticId;
	}

	public String getWalkerId() {
		return walkerId;
	}

	public void setWalkerId(String walkerId) {
		this.walkerId = walkerId;
	}

	public Integer getWalkerIndex() {
		return walkerIdx;
	}

	public int getRandomWalk() {
		return randomWalk;
	}

	public String getAnchor() {
		return anchor;
	}

	public String getAi() {
		return ai;
	}

	public int getState() {
		if (state == null)
			return 0;
		return state;
	}

	public boolean isAerialSpawn() {
		return aerialSpawn != null && aerialSpawn;
	}

	public TemporarySpawn getTemporarySpawn() {
		return temporaySpawn;
	}
}
