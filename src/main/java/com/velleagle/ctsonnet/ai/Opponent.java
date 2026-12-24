package com.velleagle.ctsonnet.ai;

/**
 * まわりを走っている車 1 台（AI でもプレイヤーでも）。
 *
 * @param x     位置 X
 * @param z     位置 Z
 * @param y     位置 Y（立体交差の上下を見分けるため）
 * @param vx    速度 X [m/s]
 * @param vz    速度 Z [m/s]
 * @param yaw   向き [rad]
 * @param length 車の長さ [m]
 */
public record Opponent(double x, double z, double y, double vx, double vz, double yaw, double length) {
}
