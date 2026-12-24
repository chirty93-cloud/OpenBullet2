package org.openbullet.simulation;

/** Evaluates an in-memory synthetic timeline using only its supplied readings. */
@FunctionalInterface
public interface ControlSimulation {
    SimulationResult evaluate(ControlScenario scenario);
}
