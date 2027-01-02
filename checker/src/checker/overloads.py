"""Tell a call of the student's function from a call of the library function with its name.

Two questions of C++ overload resolution are answered as far as the file shows the types: can one
of the student's overloads take the arguments, and does an argument bring in the namespace of
another one (argument-dependent lookup). A type that is not known never rules a function out.
"""

from __future__ import annotations

from dataclasses import dataclass, replace
from typing import Literal

from tree_sitter import Node

from checker.scopes import CLASSES, Decl, Found, Scope, Table, name_parts, text, unwrap, walk
from checker.steps import Steps

_CONTAINERS = frozenset(
    {
        "vector",
        "deque",
        "list",
        "forward_list",
        "array",
        "set",
        "multiset",
        "unordered_set",
        "map",
        "multimap",
        "unordered_map",
        "valarray",
        "stack",
        "queue",
    }
)
_LIBRARY_TYPES = frozenset({"string", "basic_string", "pair", "tuple"})
_ITERATOR_MEMBERS = frozenset({"begin", "end", "cbegin", "cend", "rbegin", "rend"})
_ITERATOR_CALLS = frozenset({"begin", "end", "cbegin", "cend", "next", "prev"})
_CASTS = frozenset({"static_cast", "reinterpret_cast", "const_cast"})
# Arithmetic types from the lowest to the highest rank of the usual conversions.
_RANKS = (
    "int",
    "unsigned int",
    "long",
    "unsigned long",
    "long long",
    "unsigned long long",
    "float",
    "double",
    "long double",
)
_SIZED = {
    "size_t": "unsigned long",
    "size_type": "unsigned long",
    "ptrdiff_t": "long",
    "int8_t": "signed char",
    "int16_t": "short",
    "int32_t": "int",
    "int64_t": "long",
    "uint8_t": "unsigned char",
    "uint16_t": "unsigned short",
    "uint32_t": "unsigned int",
    "uint64_t": "unsigned long",
}
Use = Literal["library", "own", "unsure"]

# Library templates that take any two integer types, and the headers that declare them (checked
# with g++ 13): without one of these the student's function is the only one.
_ANY_INTEGERS = frozenset({"gcd", "lcm"})
_INTEGER_HEADERS = frozenset({"numeric", "random", "bits/stdc++.h"})

_DEPTH = 12  # expressions and aliases followed one inside the other


@dataclass(frozen=True)
class Kind:
    """What is known of the type of an expression or a parameter."""

    base: str  # number, own, container, iterator, null, library, or "" when it is not known
    depth: int = 0  # pointer and array levels
    owner: Scope | None = None  # the student's class
    written: Node | None = None  # the type as written
    number: str = ""  # the arithmetic type, "" when it is not known


_UNKNOWN = Kind("")


@dataclass(frozen=True)
class Signature:
    params: list[Kind]
    required: int  # parameters without a default value
    open_end: bool  # a pack or "..." takes any more arguments


def _number(name: str, depth: int = 0) -> Kind:
    return Kind("number", depth, number=name)


def _spelled(words: str) -> str:
    """One name for ``long``, ``long int`` and ``int long``."""
    if words == "bool":
        return words
    parts = words.split()
    if set(parts) - {"signed", "unsigned", "short", "long", "int", "char", "float", "double"}:
        return ""
    for base in ("char", "float", "double"):
        if base in parts:
            prefix = [p for p in ("signed", "unsigned", "long") if p in parts]
            return " ".join([*prefix, base])
    size = "short" if "short" in parts else " ".join(["long"] * parts.count("long")) or "int"
    return f"unsigned {size}" if "unsigned" in parts else size


def _promoted(number: str) -> str:
    small = ("bool", "char", "signed char", "unsigned char", "short", "unsigned short")
    return "int" if number in small else number


def _combined(left: str, right: str) -> str:
    """The type of ``left + right``, or "" when it is not known."""
    left, right = _promoted(left), _promoted(right)
    if left not in _RANKS or right not in _RANKS:
        return ""
    if {left, right} == {"long long", "unsigned long"}:
        return "unsigned long long"
    return max(left, right, key=_RANKS.index)


def _literal(written: str) -> str:
    digits = written.lower().replace("'", "")
    if not digits.startswith("0x") and any(c in digits for c in ".e"):
        return {"f": "float", "l": "long double"}.get(digits[-1], "double")
    suffix = digits[len(digits.rstrip("ul")) :]
    size = {0: "int", 1: "long", 2: "long long"}[min(suffix.count("l"), 2)]
    if size == "int" and len(digits) > 9:
        return ""  # may need a larger type
    return f"unsigned {size}" if "u" in suffix else size


class Calls:
    def __init__(self, table: Table, steps: Steps, headers: frozenset[str]) -> None:
        self._table = table
        self._headers = headers
        self._steps = steps
        self._kinds: dict[int, Kind] = {}
        self._signatures: dict[int, Signature | None] = {}

    # --- which function ---------------------------------------------------------------------------

    def _arguments(self, call: Node) -> list[Node]:
        listed = call.child_by_field_name("arguments")
        return [c for c in listed.named_children if c.type != "comment"] if listed else []

    def fits(self, functions: list[Decl], call: Node | None) -> bool | None:
        """Whether one of the student's overloads can take this call; None when not known."""
        if call is None:
            return None
        function = call.child_by_field_name("function")
        explicit = function is not None and any(
            n.type == "template_function" for n in (function, *function.children)
        )
        if explicit and not any(d.template for d in functions):
            return False
        args = self._arguments(call)
        if any(a.type == "parameter_pack_expansion" for a in args):
            return None
        kinds = [self.kind(a) for a in args]
        for decl in functions:
            self._steps.spend(2 + 2 * len(kinds))
            takes = self._signature(decl)
            if takes is None:
                return None
            if len(args) < takes.required or (len(args) > len(takes.params) and not takes.open_end):
                continue
            if not any(_clash(p, k) for p, k in zip(takes.params, kinds, strict=False)):
                return True
        return False

    def _signature(self, decl: Decl) -> Signature | None:
        if decl.node.id not in self._signatures:
            listed = decl.node.child_by_field_name("parameters")
            self._signatures[decl.node.id] = None if listed is None else self._read(listed)
        return self._signatures[decl.node.id]

    def _read(self, listed: Node) -> Signature:
        params = _parameters(listed)
        packs = [p.type == "variadic_parameter_declaration" for p in params]
        return Signature(
            [
                _UNKNOWN if pack else self._parameter_kind(p)
                for p, pack in zip(params, packs, strict=True)
            ],
            sum(p.type == "parameter_declaration" for p in params),
            any(packs) or any(c.type == "..." for c in listed.children),
        )

    def library_is_closer(self, name: str, functions: list[Decl], call: Node) -> bool:
        """``gcd(long long, long long)`` called with two ints: C++ converts for the student's
        function and not for the template ``std::gcd``, so it calls the library's."""
        if name not in _ANY_INTEGERS or self._headers.isdisjoint(_INTEGER_HEADERS):
            return False
        args = self._arguments(call)
        kinds = [self.kind(a) for a in args]
        if len(kinds) != 2 or any(k.depth or not (k.number or k.base == "number") for k in kinds):
            return False
        viable = [d for d in functions if self.fits([d], call) is not False]
        return bool(viable) and all(self._converts(d, kinds) for d in viable)

    def _converts(self, decl: Decl, kinds: list[Kind]) -> bool:
        """Whether an argument certainly needs a conversion to fit its parameter."""
        takes = self._signature(decl)
        return any(
            p.depth > 0
            or p.base in ("own", "container", "library", "iterator")
            or (p.number and k.number and p.number != k.number)
            for p, k in zip(takes.params if takes else [], kinds, strict=False)
        )

    def has_library_type(self, call: Node) -> bool:
        """Whether an argument makes the call look into namespace ``std`` by itself."""
        kinds = [self.kind(a) for a in self._arguments(call)]
        return any(k.base in ("iterator", "container", "library") for k in kinds)

    def by_argument(self, name: str, call: Node, seen: list[Decl]) -> Use:
        """Whose function a call means when no declaration in scope can take it."""
        others = [
            d
            for d in self._table.by_name.get(name, ())
            if d.kind in ("fn", "friend")
            and (d.kind == "friend" or d.scope.kind == "ns")
            and d not in seen
            and self.fits([d], call) is not False
        ]
        if not others:
            return "library"
        owners: dict[int, Scope] = {}
        unknown = False
        for argument in self._arguments(call):
            mine, open_ = self.associated(self.kind(argument))
            owners |= mine
            unknown |= open_
        reached = set(owners)
        for scope in owners.values():
            if scope.kind == "ns":
                # the associated namespace may import the function with a using-declaration
                inside = Found()
                self._table.take(self._table.space_members(scope, name), inside)
                reached |= {id(d.scope) for d in inside.own}
        if any(id(d.scope) in reached or id(d.scope.namespace()) in owners for d in others):
            return "own"
        return "unsure" if unknown else "library"

    def associated(self, kind: Kind) -> tuple[dict[int, Scope], bool]:
        """Scopes that argument-dependent lookup searches for one argument; and "not known"."""
        owners: dict[int, Scope] = {}

        def add(cls: Scope) -> None:
            space = cls.namespace()
            owners[id(cls)] = cls
            owners[id(space)] = space

        if kind.owner is not None:
            add(kind.owner)
            for base in kind.owner.bases:
                target = self._table.class_of(base, kind.owner.parent or self._table.root)
                if target is not None:
                    add(target)
            return owners, False
        if kind.written is None:
            return owners, not kind.base
        unknown = False
        for leaf in walk(kind.written):
            self._steps.spend()
            if leaf.type not in ("type_identifier", "template_type", "qualified_identifier"):
                continue
            scope = self._table.at[leaf.id]
            target = self._table.class_of(leaf, scope)
            if target is not None:
                add(target)
            elif leaf.type == "type_identifier":
                found = self._table.lookup(text(leaf), scope, leaf.start_byte)
                unknown |= any(d.kind == "tparam" for d in found.own)
        return owners, unknown

    # --- types ------------------------------------------------------------------------------------

    def _parameter_kind(self, node: Node) -> Kind:
        declarator = node.child_by_field_name("declarator")
        inside = [n.type for n in walk(declarator)]
        if any(kind.endswith("function_declarator") for kind in inside):
            return _UNKNOWN
        if declarator is not None and declarator.type.startswith("abstract"):
            depth = sum(
                kind in ("abstract_pointer_declarator", "abstract_array_declarator")
                for kind in inside
            )
        else:
            depth = unwrap(declarator)[2]
        return self._type(node.child_by_field_name("type"), depth)

    def _type(self, node: Node | None, depth: int, guard: int = 0) -> Kind:
        self._steps.spend()
        if node is None or guard > _DEPTH or node.type == "placeholder_type_specifier":
            return _UNKNOWN
        if node.type in ("primitive_type", "sized_type_specifier"):
            words = text(node)
            if words == "void":
                return Kind("", depth)
            return _number(_spelled(words) or _SIZED.get(words, ""), depth)
        scope = self._table.at[node.id]
        if node.type in CLASSES:
            owner = self._table.class_of(node, scope)
            return Kind("own", depth, owner) if owner is not None else _UNKNOWN
        parts = name_parts(node)[1]
        if not parts:
            return _UNKNOWN
        for decl in self._table.named(node, scope).own:
            if decl.kind == "alias":
                inside = decl.type_node
                if inside is not None and inside.type == "type_descriptor":
                    levels = _pointer_levels(inside)
                    written = inside.child_by_field_name("type")
                    return self._type(written, depth + levels, guard + 1)
                return self._type(inside, depth + decl.depth, guard + 1)
            if decl.kind == "type" and decl.target is not None:
                return Kind("own", depth, decl.target)
            return Kind("", depth, None, node)
        last = parts[-1]
        if last == "iterator" or last.endswith("_iterator"):
            return Kind("iterator", depth, None, node)
        if last in _SIZED:
            return _number(_SIZED[last], depth)
        if last.endswith("_t") and last.removeprefix("u").startswith("int"):
            return _number("", depth)
        if last in _CONTAINERS:
            return Kind("container", depth, None, node)
        known = last in _LIBRARY_TYPES or parts[0] == "std"
        return Kind("library" if known else "", depth, None, node)

    def _descriptor(self, node: Node | None) -> Kind:
        """The type between the brackets of a cast."""
        if node is None or node.type != "type_descriptor":
            return self._type(node, 0)
        return self._type(node.child_by_field_name("type"), _pointer_levels(node))

    def kind(self, node: Node | None, guard: int = 0) -> Kind:
        """The type of an expression."""
        if node is None or guard > _DEPTH:
            return _UNKNOWN
        known = self._kinds.get(node.id)
        if known is None:
            self._steps.spend()
            known = self._kinds[node.id] = self._expression(node, guard + 1)
        return known

    def _expression(self, node: Node, guard: int) -> Kind:
        kind = node.type
        if kind == "number_literal":
            return (
                Kind("null", number="int") if text(node) == "0" else _number(_literal(text(node)))
            )
        if kind == "char_literal":
            return _number("char")
        if kind == "sizeof_expression":
            return _number("unsigned long")
        if kind in ("null", "nullptr"):
            return Kind("null")
        if kind == "parenthesized_expression":
            return self.kind(next(iter(node.named_children), None), guard)
        if kind == "this":
            return self._this(node)
        if kind in ("pointer_expression", "subscript_expression"):
            value = self.kind(node.child_by_field_name("argument"), guard)
            if kind == "pointer_expression" and text(node.children[0]) == "&":
                base = "number" if value.base == "null" else value.base
                return replace(value, base=base, depth=value.depth + 1)
            if value.depth:
                return replace(value, depth=value.depth - 1)
            if kind == "pointer_expression" or value.owner is not None:
                return _UNKNOWN
            return self._element(value)
        if kind == "binary_expression":
            return self._binary(node, guard)
        if kind in ("unary_expression", "update_expression"):
            value = self.kind(node.child_by_field_name("argument"), guard)
            if value.base not in ("number", "null") or value.depth:
                return value
            if kind == "unary_expression":
                return _number(_promoted(value.number)) if text(node)[:1] != "!" else _UNKNOWN
            return _number(value.number)
        if kind == "conditional_expression":
            yes = self.kind(node.child_by_field_name("consequence"), guard)
            no = self.kind(node.child_by_field_name("alternative"), guard)
            if (yes.base, yes.depth) != (no.base, no.depth):
                return _UNKNOWN
            return yes if yes.number == no.number else replace(yes, number="")
        if kind == "cast_expression":
            return self._descriptor(node.child_by_field_name("type"))
        if kind == "compound_literal_expression":
            return self._type(node.child_by_field_name("type"), 0)
        if kind == "call_expression":
            return self._call(node, guard)
        if kind == "field_expression":
            owner = self.kind(node.child_by_field_name("argument"), guard).owner
            field = text(node.child_by_field_name("field"))
            members = self._table.class_member(owner, field) if owner is not None else []
            return self._variable(members[0], guard) if members else _UNKNOWN
        if kind in ("identifier", "qualified_identifier"):
            own = self._table.named(node, self._table.at[node.id]).own
            return self._variable(own[0], guard) if own else _UNKNOWN
        return _UNKNOWN

    def _this(self, node: Node) -> Kind:
        at: Scope | None = self._table.at[node.id]
        while at is not None and at.kind != "class":
            if at.via:
                around = at.parent or self._table.root
                for decl in self._table.qualified(at.via, around, False).own:
                    if decl.target is not None:
                        return Kind("own", 1, decl.target)
            at = at.parent
        return Kind("own", 1, at) if at is not None else _UNKNOWN

    def _binary(self, node: Node, guard: int) -> Kind:
        operator = text(node.child_by_field_name("operator"))
        if operator in ("<", ">", "<=", ">=", "==", "!=", "&&", "||"):
            return _UNKNOWN
        left = self.kind(node.child_by_field_name("left"), guard)
        right = self.kind(node.child_by_field_name("right"), guard)
        for side, other in ((left, right), (right, left)):
            if side.depth or side.base == "iterator":
                if operator == "-" and (other.depth or other.base == "iterator"):
                    return _number("long")
                return side
        if not {left.base, right.base} <= {"number", "null"}:
            return _UNKNOWN
        if operator in ("<<", ">>"):
            return _number(_promoted(left.number))
        return _number(_combined(left.number, right.number))

    def _variable(self, decl: Decl, guard: int) -> Kind:
        if decl.kind != "var":
            return _UNKNOWN
        if decl.target is not None:  # an enumerator has the type of its enumeration
            return Kind("own", 0, decl.target)
        written = decl.type_node
        if written is None or written.type != "placeholder_type_specifier":
            return self._type(written, decl.depth)
        for declarator in decl.node.children_by_field_name("declarator"):
            value = declarator.child_by_field_name("value")
            if value is not None and text(unwrap(declarator)[0]) == decl.name:
                return self.kind(value, guard) if value.type != "argument_list" else _UNKNOWN
        return _UNKNOWN

    def _call(self, node: Node, guard: int) -> Kind:
        function = node.child_by_field_name("function")
        if function is None:
            return _UNKNOWN
        if function.type == "field_expression":
            return self._member_call(function, guard)
        if function.type == "primitive_type":
            return self._type(function, 0)
        parts = name_parts(function)[1]
        if not parts:
            return _UNKNOWN
        last = parts[-1]
        if last in _CASTS:
            listed = function.child_by_field_name("arguments")
            return self._descriptor(next(iter(listed.named_children), None)) if listed else _UNKNOWN
        scope = self._table.at[function.id]
        owner = self._table.class_of(function, scope)
        if owner is not None:
            return Kind("own", 0, owner)
        own = self._table.named(function, scope).own
        if own:
            return self._returned(own[0])
        if last in _ITERATOR_CALLS:
            base = self.kind(next(iter(self._arguments(node)), None), guard)
            return base if base.depth or base.owner else Kind("iterator", 0, None, base.written)
        if function.type == "template_type" or last in _CONTAINERS:
            return self._type(function, 0)
        return _UNKNOWN

    def _member_call(self, function: Node, guard: int) -> Kind:
        base = self.kind(function.child_by_field_name("argument"), guard)
        name = text(function.child_by_field_name("field"))
        if base.owner is not None:
            members = self._table.class_member(base.owner, name)
            return self._returned(members[0]) if members else _UNKNOWN
        if name in _ITERATOR_MEMBERS:
            return Kind("iterator", 0, None, base.written)
        if name in ("front", "back", "at"):
            return self._element(base)
        if name in ("data", "c_str"):
            return Kind("", 1)
        return _number("unsigned long") if name in ("size", "length", "count") else _UNKNOWN

    def _element(self, container: Kind) -> Kind:
        """The type of ``v[i]``, from the type arguments of ``v``."""
        unknown = Kind("", 0, None, container.written)
        written = container.written
        while written is not None and written.type == "qualified_identifier":
            written = written.child_by_field_name("name")
        listed = written.child_by_field_name("arguments") if written is not None else None
        if container.base != "container" or written is None or listed is None:
            return unknown
        types = [c for c in listed.named_children if c.type == "type_descriptor"]
        place = 1 if "map" in text(written.child_by_field_name("name")) else 0
        element = self._descriptor(types[place]) if len(types) > place else unknown
        return element if element.base else unknown

    def _returned(self, decl: Decl) -> Kind:
        if decl.kind != "fn" or decl.type_node is None:
            return _UNKNOWN
        depth = 0
        above = self._table.parent(decl.node)
        while above is not None and above.type in ("pointer_declarator", "reference_declarator"):
            depth += above.type == "pointer_declarator"
            above = self._table.parent(above)
        return self._type(decl.type_node, depth)


def _parameters(listed: Node) -> list[Node]:
    params = [c for c in listed.named_children if c.type.endswith("parameter_declaration")]
    return [] if len(params) == 1 and text(params[0]).strip() == "void" else params


def _pointer_levels(descriptor: Node) -> int:
    return sum(n.type == "abstract_pointer_declarator" for n in walk(descriptor))


def _clash(param: Kind, arg: Kind) -> bool:
    """True when the argument certainly cannot be passed to the parameter."""
    pointer, passed = param.depth > 0, arg.depth > 0
    if param.owner is not None and not pointer and arg.owner is None:
        closed = not param.owner.converts_from and not param.owner.bases
        return closed and (passed or arg.base in ("number", "iterator", "container"))
    if arg.owner is not None and not passed and param.owner is None:
        closed = not arg.owner.converts_to and not arg.owner.bases
        return closed and (pointer or param.base in ("number", "container"))
    if not pointer and (not param.base or param.number == "bool"):
        return False  # not known, or a bool, which also takes a pointer
    if passed:
        # a pointer to an unknown type still is a pointer
        return not pointer and param.base in ("number", "container")
    if arg.base == "null":
        return param.base == "container" and not pointer
    if arg.base in ("number", "iterator", "container"):
        others = {"number", "container"} - ({arg.base} if arg.base != "iterator" else set())
        return pointer or param.base in others
    return False
