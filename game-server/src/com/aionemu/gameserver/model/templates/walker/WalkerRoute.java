package com.aionemu.gameserver.model.templates.walker;

import java.util.List;

import jakarta.xml.bind.Unmarshaller;
import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlEnum;
import jakarta.xml.bind.annotation.XmlList;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlType;

/**
 * @author KKnD
 */
@XmlRootElement(name = "route")
@XmlAccessorType(XmlAccessType.FIELD)
public class WalkerRoute {

	@XmlType(name = "LoopType")
	@XmlEnum
	public enum LoopType {
		NONE,
		NORMAL,
		WALK_BACK
	}

	@XmlElement(name = "step", required = true)
	private List<RouteStep> routeStepList;

	@XmlAttribute(name = "id", required = true)
	private String routeId;

	@XmlList
	@XmlAttribute(name = "rows")
	private int[] rows;

	@XmlAttribute(name = "loop")
	private LoopType loopType = LoopType.NORMAL;

	void afterUnmarshal(Unmarshaller u, Object parent) {
		if (loopType == LoopType.WALK_BACK) { // add steps in backward order, so npcs turn and walk the same way back
			for (int i = routeStepList.size() - 2; i > 0; i--) { // skip first and last step
				RouteStep step = routeStepList.get(i);
				routeStepList.add(new RouteStep(step.getX(), step.getY(), step.getZ(), step.getRestTime(), step.getMoveMotion(), step.getStayMotion(),
					step.getArrivalMotion(), step.getDepartureMotion(), step.getArrivalMsg(), step.getDepartureMsg()));
			}
		}
		for (int i = 0; i < routeStepList.size() - 1; i++) {
			RouteStep step = routeStepList.get(i);
			step.setStepIndex(i);
		}
		RouteStep lastStep = routeStepList.get(routeStepList.size() - 1);
		lastStep.setStepIndex(routeStepList.size() - 1);
		lastStep.setIsLastStep(true);
	}

	public List<RouteStep> getRouteSteps() {
		return routeStepList;
	}

	public RouteStep getRouteStep(int stepIndex) {
		return routeStepList.get(stepIndex);
	}

	public String getRouteId() {
		return routeId;
	}

	public LoopType getLoopType() {
		return loopType;
	}

	public int[] getRows() {
		return rows;
	}

}
