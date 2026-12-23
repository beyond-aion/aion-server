package com.aionemu.gameserver.model.items;

/**
 * @author ATracer
 */
public class ItemCooldown {

	/**
	 * time of next reuse
	 */
	private long time;
	/**
	 * Use delay in ms
	 */
	private int useDelay;

	public ItemCooldown(long time, int useDelay) {
		this.time = time;
		this.useDelay = useDelay;
	}

	public long getReuseTime() {
		return time;
	}

	public int getUseDelay() {
		return useDelay;
	}
}
