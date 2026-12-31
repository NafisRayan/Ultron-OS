"""Exact arithmetic. Reads the expression as a syntax tree and never runs it."""

from __future__ import annotations

import ast
import math
import operator

_FUNCS = {
    "sqrt": math.sqrt,
    "sin": math.sin,
    "cos": math.cos,
    "tan": math.tan,
    "log": math.log10,
    "ln": math.log,
    "abs": abs,
    "round": round,
    "floor": math.floor,
    "ceil": math.ceil,
}
_CONST = {"pi": math.pi, "e": math.e}
_OPS = {
    ast.Add: operator.add,
    ast.Sub: operator.sub,
    ast.Mult: operator.mul,
    ast.Div: operator.truediv,
    ast.Mod: math.fmod,
}


def _power(a: float, b: float) -> float:
    try:
        # Floats, so 9**9**9 overflows at once instead of filling the memory.
        value = float(a) ** float(b)
    except OverflowError:
        raise ValueError("The result is too large") from None
    if isinstance(value, complex):
        raise ValueError("The result is not a real number")
    exact = isinstance(a, int) and isinstance(b, int) and b >= 0 and abs(value) < 2**200
    return a**b if exact else value


def _walk(node: ast.AST) -> float:
    if isinstance(node, ast.Expression):
        return _walk(node.body)
    if isinstance(node, ast.Constant) and type(node.value) in (int, float):
        return node.value
    if isinstance(node, ast.Name) and node.id.lower() in _CONST:
        return _CONST[node.id.lower()]
    if isinstance(node, ast.UnaryOp) and isinstance(node.op, ast.USub | ast.UAdd):
        value = _walk(node.operand)
        return -value if isinstance(node.op, ast.USub) else value
    if isinstance(node, ast.BinOp):
        a, b = _walk(node.left), _walk(node.right)
        if isinstance(node.op, ast.Pow):
            return _power(a, b)
        if type(node.op) in _OPS:
            return _OPS[type(node.op)](a, b)
    if (
        isinstance(node, ast.Call)
        and isinstance(node.func, ast.Name)
        and len(node.args) == 1
        and not node.keywords
        and node.func.id.lower() in _FUNCS
    ):
        return _FUNCS[node.func.id.lower()](_walk(node.args[0]))
    raise ValueError(
        "Only numbers, + - * / % ^, brackets and simple functions work here"
    )


def calculate(expression: str) -> float:
    if len(expression) > 500:
        raise ValueError("Expression too long")
    try:
        tree = ast.parse(expression.strip().replace("^", "**"), mode="eval")
        value = _walk(tree)
        if not math.isfinite(value):
            raise ValueError("The result is too large")
        return value
    except ZeroDivisionError:
        raise ValueError("Division by zero") from None
    except (SyntaxError, RecursionError, MemoryError):
        raise ValueError("That is not a valid expression") from None
    except OverflowError:
        raise ValueError("The result is too large") from None
