package com.flowcity.sim;

import com.flowcity.contract.CarState;
import java.util.List;

/**
 * Mutable state for a single vehicle. Internal to the simulation engine;
 * not part of the shared contract. Fields are owned by the edge-update
 * phase of the tick loop (SPEC section 10).
 */
class Car {
    int id;
    String originId;
    String destId;
    List<String> path;
    int pathIndex;
    String currentEdgeId;
    int lane;
    double posM;
    double prevPosM;
    double speedMps;
    CarState state;
    int routeChoiceIndex;
    int flashTicks;
    int hop;
    String parkedNodeId;
    int parkSlot;
    java.util.List<Double> emaCosts;
    double tripTimeSec;
    double experiencedLatencyMin;
    double spawnTimeOffset;
    long bornTick;
    long lastRerouteTick;

    Car(int id, String originId, String destId, java.util.List<String> path,
        int lane, long bornTick, double initialSpeedMps) {
        this.id = id;
        this.originId = originId;
        this.destId = destId;
        this.path = path;
        this.pathIndex = 0;
        this.currentEdgeId = path.isEmpty() ? null : path.get(0);
        this.lane = lane;
        this.posM = 0.0;
        this.prevPosM = 0.0;
        this.speedMps = initialSpeedMps;
        this.state = CarState.DRIVING;
        this.routeChoiceIndex = 0;
        this.flashTicks = 0;
        this.hop = -1;
        this.parkedNodeId = null;
        this.parkSlot = -1;
        this.emaCosts = new java.util.ArrayList<>();
        this.tripTimeSec = 0.0;
        this.experiencedLatencyMin = 0.0;
        this.spawnTimeOffset = 0.0;
        this.bornTick = bornTick;
        this.lastRerouteTick = bornTick;
    }

    double completedTripTimeSec(long currentTick) {
        return (currentTick - bornTick) / 30.0;
    }
}
