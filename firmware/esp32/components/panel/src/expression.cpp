#include "expression.h"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>

namespace {

// AnimatedFloatExpression and NanMap in androidx.compose.remote:remote-core 1.0.0-alpha25.
constexpr int REFERENCE_MASK = 0x3FFFFF;
constexpr int REGION_SHIFT = 20;
constexpr int REGION_ARRAY = 2;
constexpr int REGION_OPERATOR = 3;
constexpr int FIRST_VARIABLE = 42;
constexpr int OPERATOR_OFFSET = 0x310000;

constexpr int ADD = OPERATOR_OFFSET + 1;
constexpr int SUB = OPERATOR_OFFSET + 2;
constexpr int MUL = OPERATOR_OFFSET + 3;
constexpr int DIV = OPERATOR_OFFSET + 4;
constexpr int MOD = OPERATOR_OFFSET + 5;
constexpr int MIN = OPERATOR_OFFSET + 6;
constexpr int MAX = OPERATOR_OFFSET + 7;
constexpr int POW = OPERATOR_OFFSET + 8;
constexpr int SQRT = OPERATOR_OFFSET + 9;
constexpr int ABS = OPERATOR_OFFSET + 10;
constexpr int SIGN = OPERATOR_OFFSET + 11;
constexpr int COPY_SIGN = OPERATOR_OFFSET + 12;
constexpr int EXP = OPERATOR_OFFSET + 13;
constexpr int FLOOR = OPERATOR_OFFSET + 14;
constexpr int LOG = OPERATOR_OFFSET + 15;
constexpr int LN = OPERATOR_OFFSET + 16;
constexpr int ROUND = OPERATOR_OFFSET + 17;
constexpr int SIN = OPERATOR_OFFSET + 18;
constexpr int COS = OPERATOR_OFFSET + 19;
constexpr int TAN = OPERATOR_OFFSET + 20;
constexpr int ASIN = OPERATOR_OFFSET + 21;
constexpr int ACOS = OPERATOR_OFFSET + 22;
constexpr int ATAN = OPERATOR_OFFSET + 23;
constexpr int ATAN2 = OPERATOR_OFFSET + 24;
constexpr int MAD = OPERATOR_OFFSET + 25;
constexpr int IF_ELSE = OPERATOR_OFFSET + 26;
constexpr int CLAMP = OPERATOR_OFFSET + 27;
constexpr int CBRT = OPERATOR_OFFSET + 28;
constexpr int DEG = OPERATOR_OFFSET + 29;
constexpr int RAD = OPERATOR_OFFSET + 30;
constexpr int CEIL = OPERATOR_OFFSET + 31;
constexpr int SQUARE_SUM = OPERATOR_OFFSET + 43;
constexpr int STEP = OPERATOR_OFFSET + 44;
constexpr int SQUARE = OPERATOR_OFFSET + 45;
constexpr int DUP = OPERATOR_OFFSET + 46;
constexpr int HYPOT = OPERATOR_OFFSET + 47;
constexpr int SWAP = OPERATOR_OFFSET + 48;
constexpr int LERP = OPERATOR_OFFSET + 49;
constexpr int SMOOTH_STEP = OPERATOR_OFFSET + 50;
constexpr int LOG2 = OPERATOR_OFFSET + 51;
constexpr int INV = OPERATOR_OFFSET + 52;
constexpr int FRACT = OPERATOR_OFFSET + 53;
constexpr int PING_PONG = OPERATOR_OFFSET + 54;
constexpr int NOP = OPERATOR_OFFSET + 55;
constexpr int CHANGE_SIGN = OPERATOR_OFFSET + 73;

constexpr float DEGREES_PER_RADIAN = 57.29578f;
constexpr float RADIANS_PER_DEGREE = 0.017453292f;

/** How many numbers [op] takes off the stack, or -1 when the panel does not know it. */
int operandsOf(int op) {
    switch (op) {
        case NOP:
            return 0;
        case SQRT:
        case ABS:
        case SIGN:
        case EXP:
        case FLOOR:
        case LOG:
        case LN:
        case ROUND:
        case SIN:
        case COS:
        case TAN:
        case ASIN:
        case ACOS:
        case ATAN:
        case CBRT:
        case DEG:
        case RAD:
        case CEIL:
        case SQUARE:
        case DUP:
        case LOG2:
        case INV:
        case FRACT:
        case CHANGE_SIGN:
            return 1;
        case ADD:
        case SUB:
        case MUL:
        case DIV:
        case MOD:
        case MIN:
        case MAX:
        case POW:
        case COPY_SIGN:
        case ATAN2:
        case SQUARE_SUM:
        case STEP:
        case HYPOT:
        case SWAP:
        case PING_PONG:
            return 2;
        case MAD:
        case IF_ELSE:
        case CLAMP:
        case LERP:
        case SMOOTH_STEP:
            return 3;
        default:
            return -1;
    }
}

float smoothStep(float value, float high, float low) {
    if (value < low) return 0.f;
    if (value > high) return 1.f;
    float along = (value - low) / (high - low);
    return along * along * (3.f - 2.f * along);
}

float pingPong(float value, float limit) {
    float around = std::fmod(value, limit * 2.f);
    return around < limit ? around : limit * 2.f - around;
}

float unary(int op, float a) {
    switch (op) {
        case SQRT: return std::sqrt(a);
        case ABS: return std::fabs(a);
        case SIGN: return a > 0.f ? 1.f : (a < 0.f ? -1.f : a);
        case EXP: return std::exp(a);
        case FLOOR: return std::floor(a);
        case LOG: return std::log10(a);
        case LN: return std::log(a);
        case ROUND: return std::floor(a + 0.5f);
        case SIN: return std::sin(a);
        case COS: return std::cos(a);
        case TAN: return std::tan(a);
        case ASIN: return std::asin(a);
        case ACOS: return std::acos(a);
        case ATAN: return std::atan(a);
        case CBRT: return std::pow(a, 1.f / 3.f);
        case DEG: return a * DEGREES_PER_RADIAN;
        case RAD: return a * RADIANS_PER_DEGREE;
        case CEIL: return std::ceil(a);
        case SQUARE: return a * a;
        case LOG2: return std::log2(a);
        case INV: return 1.f / a;
        case FRACT: return a - std::trunc(a);
        default: return -a;
    }
}

float binary(int op, float a, float b) {
    switch (op) {
        case ADD: return a + b;
        case SUB: return a - b;
        case MUL: return a * b;
        case DIV: return a / b;
        case MOD: return std::fmod(a, b);
        case MIN: return std::min(a, b);
        case MAX: return std::max(a, b);
        case POW: return std::pow(a, b);
        case COPY_SIGN: return std::copysign(a, b);
        case ATAN2: return std::atan2(a, b);
        case SQUARE_SUM: return a * a + b * b;
        case STEP: return a > b ? 1.f : 0.f;
        case HYPOT: return std::hypot(a, b);
        default: return pingPong(a, b);
    }
}

float ternary(int op, float a, float b, float c) {
    switch (op) {
        case MAD: return c + b * a;
        case IF_ELSE: return c > 0.f ? b : a;
        case CLAMP: return std::min(std::max(a, c), b);
        case LERP: return a + (b - a) * c;
        default: return smoothStep(a, b, c);
    }
}

void apply(int op, int operands, std::vector<float>* stack) {
    size_t top = stack->size() - 1;
    if (op == NOP) return;
    if (op == DUP) {
        float copy = stack->back();
        stack->push_back(copy);
        return;
    }
    if (op == SWAP) {
        std::swap((*stack)[top], (*stack)[top - 1]);
        return;
    }
    size_t first = stack->size() - static_cast<size_t>(operands);
    float answer = 0;
    if (operands == 1) answer = unary(op, (*stack)[first]);
    else if (operands == 2) answer = binary(op, (*stack)[first], (*stack)[first + 1]);
    else answer = ternary(op, (*stack)[first], (*stack)[first + 1], (*stack)[first + 2]);
    stack->resize(first);
    stack->push_back(answer);
}

}  // namespace

bool isReference(float value) {
    uint32_t bits = 0;
    std::memcpy(&bits, &value, sizeof(bits));
    return (bits & 0x7F800000u) == 0x7F800000u && (bits & 0x007FFFFFu) != 0;
}

int referenceId(float value) {
    uint32_t bits = 0;
    std::memcpy(&bits, &value, sizeof(bits));
    return static_cast<int>(bits & REFERENCE_MASK);
}

bool evaluateExpression(
    const std::vector<float>& values,
    const std::unordered_map<int, float>& variables,
    float* result,
    int* unknown
) {
    *unknown = 0;
    std::vector<float> stack;
    stack.reserve(values.size());
    for (float value : values) {
        if (!isReference(value)) {
            stack.push_back(value);
            continue;
        }
        int id = referenceId(value);
        int region = id >> REGION_SHIFT;
        if (region == REGION_OPERATOR) {
            int operands = operandsOf(id);
            if (operands < 0) {
                *unknown = id;
                return false;
            }
            if (stack.size() < static_cast<size_t>(operands)) return false;
            apply(id, operands, &stack);
            continue;
        }
        auto found = variables.find(id);
        if (region == REGION_ARRAY || (found == variables.end() && id < FIRST_VARIABLE)) {
            *unknown = id;
            return false;
        }
        stack.push_back(found == variables.end() ? 0.f : found->second);
    }
    if (stack.size() != 1 || !std::isfinite(stack.back())) return false;
    *result = stack.back();
    return true;
}
