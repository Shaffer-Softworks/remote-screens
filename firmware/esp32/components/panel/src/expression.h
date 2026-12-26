#pragma once

#include <unordered_map>
#include <vector>

/** Whether [value] is a NaN that carries an id instead of a number. */
bool isReference(float value);

/** The id inside a [value] that [isReference]. */
int referenceId(float value);

/**
 * Works out a Remote Compose float expression: numbers, ids from [variables] and operators, in postfix order.
 *
 * False leaves [result] alone: the expression is malformed, has no finite answer, or needs something the panel does
 * not have, such as an array or the time. [unknown] is then the id it stopped at, or 0.
 */
bool evaluateExpression(
    const std::vector<float>& values,
    const std::unordered_map<int, float>& variables,
    float* result,
    int* unknown
);
