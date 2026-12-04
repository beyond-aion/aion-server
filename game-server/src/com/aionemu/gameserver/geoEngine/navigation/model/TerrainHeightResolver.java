package com.aionemu.gameserver.geoEngine.navigation.model;

/**
 * Resolves TERRAIN-kind cells' height once at load time
 */
public interface TerrainHeightResolver {
	float heightAt(float x, float y);
}
