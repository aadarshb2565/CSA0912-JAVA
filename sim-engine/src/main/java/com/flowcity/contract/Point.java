package com.flowcity.contract;

/**
 * An immutable point in world space, measured in metres.
 *
 * <p>Pure value carrier with no constructor validation: coordinate-range and
 * finiteness policy is enforced by the simulation/core-stm layer, not by the
 * shared contract DTO.
 */
public record Point(double x, double y) {
}
