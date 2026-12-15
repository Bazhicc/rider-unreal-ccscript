import * as db from './database';
import type { CCScriptScope } from './ccscript_parser';

// Script declarations use standard names. Only native bindings retain internal op* aliases.
const nativeAliases: Record<string, string[]> = {
    'operator+': ['opAdd', 'opPos'], 'operator-': ['opSub', 'opNeg'], 'operator*': ['opMul'],
    'operator/': ['opDiv'], 'operator%': ['opMod'], 'operator&': ['opAnd'], 'operator|': ['opOr'],
    'operator^': ['opXor'], 'operator~': ['opCom'], 'operator!': ['opNot'],
    'operator<<': ['opShl'], 'operator>>': ['opShr'], 'operator==': ['opEquals'],
    'operator<=>': ['opCmp'], 'operator=': ['opAssign'], 'operator[]': ['opIndex'], 'operator()': ['opCall'],
    'operator++': ['opPreInc', 'opPostInc'], 'operator--': ['opPreDec', 'opPostDec'],
    'operator+=': ['opAddAssign'], 'operator-=': ['opSubAssign'], 'operator*=': ['opMulAssign'],
    'operator/=': ['opDivAssign'], 'operator%=': ['opModAssign'], 'operator&=': ['opAndAssign'],
    'operator|=': ['opOrAssign'], 'operator^=': ['opXorAssign'],
    'operator<<=': ['opShlAssign'], 'operator>>=': ['opShrAssign'],
};

export function methods(type: db.DBType, name: string): db.DBMethod[] {
    if (!type) return [];
    const result = type.findSymbols(name).filter(value => value instanceof db.DBMethod) as db.DBMethod[];
    for (const alias of nativeAliases[name] || []) {
        for (const value of type.findSymbols(alias))
            if (value instanceof db.DBMethod && !value.declaredModule) result.push(value);
    }
    return result;
}

function numeric(type: db.DBType): boolean {
    return !!type?.isPrimitive && /^(char|u?int(?:8|16|32|64)?|float(?:32|64)?|double)$/.test(type.name);
}

function conversion(actual: db.DBType, target: db.DBType): number {
    if (!actual || !target) return -1;
    if (actual === target || actual.name === target.name && actual.namespace === target.namespace
        || db.ArePrimitiveTypesEquivalent(actual.name, target.name)) return 0;
    if (actual.inheritsFrom(target.name)) return 1;
    if (numeric(actual) && numeric(target)) return /^(char|u?int(?:8|16))$/.test(actual.name) && target.name == 'int' ? 1 : 2;
    let implicit = false;
    actual.forEachSymbol(value => {
        if (!(value instanceof db.DBMethod) || !value.name.startsWith('operator ') || value.isExplicit || value.isDeleted) return;
        const result = db.LookupType(value.namespace, value.returnType);
        if (result && (result === target || db.ArePrimitiveTypesEquivalent(result.name, target.name))) implicit = true;
    });
    return implicit ? 3 : -1;
}

/** Resolve enough declared type information for editor hints; compiler diagnostics remain authoritative. */
export function resolve(scope: CCScriptScope, left: db.DBType, right: db.DBType, name: string,
    argumentsOverride?: db.DBType[]): db.DBMethod | null {
    if (!left) return null;
    const args = argumentsOverride || (right ? [right] : []);
    const candidates: { method: db.DBMethod, costs: number[] }[] = [];
    function consider(method: db.DBMethod, actual: db.DBType[], member: boolean) {
        if (method.isLocal && method.declaredModule && method.declaredModule !== scope.module.modulename) return;
        if (method.name.startsWith('opPost') && !args.length || method.name.startsWith('opPre') && args.length) return;
        if (method.name.startsWith('opPost')) actual = actual.slice(0, -1);
        const required = method.args.filter(arg => arg.defaultvalue == null).length;
        if (actual.length < required || actual.length > method.args.length) return;
        const costs = actual.map((type, i) => conversion(type, db.LookupType(method.namespace, method.args[i].typename)));
        if (costs.some(cost => cost < 0)) return;
        if (member) costs.unshift(0);
        candidates.push({ method, costs });
    }
    function collect(operator: string, owner: db.DBType, values: db.DBType[]) {
        for (const method of methods(owner, operator)) consider(method, values.slice(1), true);
        const namespaces = new Set([scope.getNamespace(), owner?.namespace, right?.namespace].filter(Boolean));
        const seen = new Set<db.DBMethod>();
        for (const namespace of namespaces) {
            for (const value of db.LookupGlobalSymbol(namespace, operator, db.DBAllowSymbol.Functions)) {
                if (!(value instanceof db.DBMethod) || seen.has(value)) continue;
                seen.add(value); consider(value, values, false);
            }
        }
    }
    collect(name, left, [left, ...args]);
    if (!candidates.length && ['operator!=', 'operator<', 'operator<=', 'operator>', 'operator>='].includes(name))
        collect(name == 'operator!=' ? 'operator==' : 'operator<=>', left, [left, ...args]);
    if (!candidates.length && right && ['operator==', 'operator!=', 'operator<', 'operator<=', 'operator>', 'operator>='].includes(name))
        collect(['operator==', 'operator!='].includes(name) ? 'operator==' : 'operator<=>', right, [right, left]);
    const best = candidates.filter(candidate => !candidates.some(other => other !== candidate
        && other.costs.length === candidate.costs.length && other.costs.every((cost, i) => cost <= candidate.costs[i])
        && other.costs.some((cost, i) => cost < candidate.costs[i])));
    const unique = [...new Set(best.map(candidate => candidate.method))];
    if (unique.length !== 1 || unique[0].isDeleted) return null;
    const method = unique[0];
    const inside = scope.getParentType();
    if (method.isPrivate && inside !== method.containingType) return null;
    if (method.isProtected && (!inside || !inside.inheritsFrom(method.containingType?.name))) return null;
    return method;
}

export function implicitScalar(type: db.DBType): db.DBType | null {
    if (!type || type.isPrimitive) return type;
    const results = new Set<db.DBType>();
    type.forEachSymbol(value => {
        if (value instanceof db.DBMethod && value.name.startsWith('operator ') && !value.isExplicit && !value.isDeleted) {
            const target = db.LookupType(value.namespace, value.returnType);
            if (target?.isPrimitive) results.add(target);
        }
    });
    return results.size == 1 ? [...results][0] : null;
}
