package com.aionemu.gameserver.model.broker;

import java.util.Collections;
import java.util.List;
import java.util.Set;

import com.aionemu.gameserver.model.gameobjects.BrokerItem;

/**
 * @author ATracer
 */
public class BrokerPlayerCache {

	private List<BrokerItem> brokerListCache = Collections.emptyList();
	private int brokerMaskCache;
	private byte brokerSoftTypeCache;
	private int brokerStartPageCache;
	private Set<Integer> itemList = Collections.emptySet();

	public List<BrokerItem> getBrokerListCache() {
		return brokerListCache;
	}

	public void setBrokerListCache(List<BrokerItem> brokerListCache) {
		this.brokerListCache = brokerListCache;
	}

	public void removeFromCache(BrokerItem item) {
		brokerListCache = brokerListCache.stream().filter(i -> !i.equals(item)).toList();
	}

	public int getBrokerMaskCache() {
		return brokerMaskCache;
	}

	public void setBrokerMaskCache(int brokerMaskCache) {
		this.brokerMaskCache = brokerMaskCache;
	}

	public byte getBrokerSortTypeCache() {
		return brokerSoftTypeCache;
	}

	public void setBrokerSortTypeCache(byte brokerSoftTypeCache) {
		this.brokerSoftTypeCache = brokerSoftTypeCache;
	}

	public int getBrokerStartPageCache() {
		return brokerStartPageCache;
	}

	/**
	 * @param the
	 *          getSearchItemList
	 */
	public Set<Integer> getSearchItemList() {
		if (this.itemList == null)
			return null;
		return this.itemList;
	}

	public void setBrokerStartPageCache(int brokerStartPageCache) {
		this.brokerStartPageCache = brokerStartPageCache;
	}

	/**
	 * @param setSearchItemsList
	 *          the searched item list to set
	 */
	public void setSearchItemsList(Set<Integer> itemList) {
		this.itemList = itemList;
	}
}
