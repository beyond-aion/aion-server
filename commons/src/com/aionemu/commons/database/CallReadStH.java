package com.aionemu.commons.database;

import java.sql.CallableStatement;
import java.sql.SQLException;

/**
 * @author ATracer
 */
public interface CallReadStH extends ReadStH {

	public void setParams(CallableStatement stmt) throws SQLException;
}
