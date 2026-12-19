package com.hpms.service.prescription.interaction;

/** Two different active ingredients of one prescription, in the order they were prescribed. */
public record IngredientPair(String ingredientA, String ingredientB) {
}
