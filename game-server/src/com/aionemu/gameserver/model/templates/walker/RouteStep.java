package com.aionemu.gameserver.model.templates.walker;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlTransient;

/**
 * @author KKnD, Rolandas
 */
@XmlRootElement(name = "step")
@XmlAccessorType(XmlAccessType.FIELD)
public class RouteStep {

	@XmlAttribute(name = "x", required = true)
	private float x;

	@XmlAttribute(name = "y", required = true)
	private float y;

	@XmlAttribute(name = "z", required = true)
	private float z;

	@XmlAttribute(name = "rest_time")
	private int restTime = 0;

	@XmlAttribute(name = "move_motion")
	private byte moveMotion = 0;

	@XmlAttribute(name = "stay_motion")
	private byte stayMotion = 0;

	@XmlAttribute(name = "arrival_motion")
	private byte arrivalMotion = 0;

	@XmlAttribute(name = "departure_motion")
	private byte departureMotion = 0;

	@XmlAttribute(name = "arrival_msg")
	private int arrivalMsg = 0;

	@XmlAttribute(name = "departure_msg")
	private int departureMsg = 0;

	@XmlTransient
	private int stepIndex;

	@XmlTransient
	private boolean isLastStep;

	protected RouteStep() {
	}

	public RouteStep(float x, float y, float z, int restTime, byte moveMotion, byte stayMotion, byte arrivalMotion, byte departureMotion, int arrivalMsg,
		int departureMsg) {
		this.x = x;
		this.y = y;
		this.z = z;
		this.restTime = restTime;
		this.moveMotion = moveMotion;
		this.stayMotion = stayMotion;
		this.arrivalMotion = arrivalMotion;
		this.departureMotion = departureMotion;
		this.arrivalMsg = arrivalMsg;
		this.departureMsg = departureMsg;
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

	public void setZ(float z) {
		this.z = z;
	}

	public int getRestTime() {
		return restTime;
	}

	public byte getMoveMotion() {
		return moveMotion;
	}

	public byte getStayMotion() {
		return stayMotion;
	}

	public byte getArrivalMotion() {
		return arrivalMotion;
	}

	public byte getDepartureMotion() {
		return departureMotion;
	}

	public int getArrivalMsg() {
		return arrivalMsg;
	}

	public int getDepartureMsg() {
		return departureMsg;
	}

	public int getStepIndex() {
		return stepIndex;
	}

	public void setStepIndex(int stepIndex) {
		this.stepIndex = stepIndex;
	}

	public boolean isLastStep() {
		return isLastStep;
	}

	public void setIsLastStep(boolean isLastStep) {
		this.isLastStep = isLastStep;
	}
}
