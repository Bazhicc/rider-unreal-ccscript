const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { resolve } = require('node:path');
const { buildSync } = require('esbuild');
const Module = require('node:module');
const grammar = require('../pegjs/ccscript.js');
const nodes = require('../grammar/node_types.js');

const compiled = buildSync({
    stdin: { contents: "export * as scripts from './ccscript_parser'; export * as db from './database'; export * as operators from './operators'; export * as completions from './parsed_completion';", resolveDir: resolve(__dirname, '../src') },
    bundle: true, platform: 'node', format: 'cjs', write: false,
}).outputFiles[0].text;

function runtime() {
    const module = new Module(__filename);
    module._compile(compiled, __filename);
    const api = module.exports;
    api.db.AddPrimitiveTypes(false);
    api.db.AddTypesFromUnreal(JSON.parse(readFileSync(resolve(__dirname, 'fixtures/native-types.json'), 'utf8')));
    api.db.AddTypesFromUnreal({
        TArray: { isStruct: true, subtypes: ['T'], properties: {}, methods: [] },
        TPair: { isStruct: true, subtypes: ['K', 'V'], properties: { Key: ['K'], Value: ['V'] }, methods: [] },
    });
    api.load = (source, name = 'Hotfix') => {
        const module = api.scripts.GetOrCreateModule(name, `C:/${name}.ccs`, `file:///C:/${name}.ccs`);
        api.scripts.UpdateModuleFromContent(module, source);
        api.scripts.ParseModule(module);
        api.scripts.PostProcessModuleTypes(module);
        api.scripts.ResolveModule(module);
        return module;
    };
    return api;
}

function parse(source, startRule = 'start') {
    return grammar.parse(source, { startRule, precedesBlock: false, endsWithSemicolon: true });
}
function allScopes(scope) { return [scope, ...scope.scopes.flatMap(allScopes)]; }
function variables(module) { return Object.fromEntries(allScopes(module.rootscope).flatMap(scope => scope.variables).map(value => [value.name, value.typename])); }

test('hotfix declarations retain standard operator identities, conversion flags and byte enums', () => {
    for (const [source, name] of [
        ['int operator+(int Other) const', 'operator+'],
        ['int operator++(int)', 'operator++'],
        ['int& operator[](int Index)', 'operator[]'],
        ['int operator()(int Offset = 1) const', 'operator()'],
        ['int operator<=>(const FValue& Other) const', 'operator<=>'],
        ['explicit operator bool() const', 'operator bool'],
        ['operator int&()', 'operator int&'],
    ]) {
        const ast = parse(source, 'start_class');
        assert.equal(ast.type, nodes.FunctionDecl, source);
        assert.equal(ast.name.value, name, source);
        assert.equal(source.slice(ast.name.start, ast.name.end).replace(/\s/g, ''), name.replace(/\s/g, ''));
    }
    assert.equal(parse('explicit operator bool() const', 'start_class').explicit, true);
    assert.equal(parse('int operator+(int Other) const = delete', 'start_class').deleted, true);
    const enumeration = parse('enum class EMode : uint8', 'start_global');
    assert.equal(enumeration.name.value, 'EMode');
    assert.equal(enumeration.underlyingType.value, 'uint8');
    assert.equal(parse('using Super = UBase', 'start_class').typename.value, 'UBase');
});

test('hotfix precedence and positional assignment arguments follow C++ expressions', () => {
    const expression = source => parse('return ' + source).children[0];
    const bitwise = expression('Mask & Flag == 0');
    assert.equal(bitwise.operator, '&');
    assert.equal(bitwise.children[1].operator, '==');
    const compare = expression('Left <=> Right < 0');
    assert.equal(compare.operator, '<');
    assert.equal(compare.children[0].operator, '<=>');
    const logical = expression('A || B && C');
    assert.equal(logical.operator, '||');
    assert.equal(logical.children[1].operator, '&&');
    const assignment = expression('Target(Value = 1, 2)').children[1].children[0];
    assert.equal(assignment.type, nodes.Assignment);
    const comma = expression('(Value = 1, Value += 2)');
    assert.equal(comma.type, nodes.CommaExpression);
    assert.equal(expression('Value = 1, Value += 2').type, nodes.CommaExpression);
    assert.equal(parse('Value = 1, Value += 2').type, nodes.CommaExpression);
    assert.equal(expression('Flag ? Value = 1 : Value = 2').type, nodes.TernaryOperation);
    assert.throws(() => expression('Target(First: 1)'));
    // Two stars are multiplication followed by dereference, never exponentiation.
    const stars = expression('Left ** Right');
    assert.equal(stars.operator, '*');
    assert.equal(stars.children[1].operator, '*');
    for (const retired of ['^^', '>>>']) assert.throws(() => expression(`Left ${retired} Right`));
});

test('hotfix literal inference preserves integer suffixes, char identity and literal array size type', () => {
    const api = runtime();
    const module = api.load(String.raw`void Literals() {
        auto Small = 42; auto Unsigned = 0x80000000u; auto SignedLarge = 5000000000ll;
        auto Maximum = 18446744073709551615ull; auto Octal = 052;
        auto Character = 'A'; auto WideCharacter = TEXT('A');
        auto Single = 1.25f; auto Double = 1.25;
        auto Text = TEXT("中文"); auto Size = sizeof(L"ABC");
        auto Order = 1 <=> 2; auto FloatOrder = 1.0 <=> 2.0;
    }`);
    const values = variables(module);
    for (const [name, type] of Object.entries({ Small: 'int', Unsigned: 'uint', SignedLarge: 'int64', Maximum: 'uint64',
        Octal: 'int', Character: 'char', WideCharacter: 'uint16', Single: 'float', Double: 'double', Text: 'FString',
        Size: 'uint64', Order: 'std::strong_ordering', FloatOrder: 'std::partial_ordering' }))
        assert.equal(values[name], type, name);
});

test('raw literal payloads cannot swallow following statements or introduce scopes', () => {
    const api = runtime();
    const module = api.load(String.raw`FString Raw() {
        auto Value = R"tag({ "quoted"; \payload })tag";
        auto Wide = LR"(中文 { } // literal payload)";
        return Value;
    }
    int Following() { return 7; }`);
    assert.ok(module.globalSymbols.some(value => value.name === 'Following'));
    assert.equal(variables(module).Value, 'FString');
    assert.equal(variables(module).Wide, 'FString');
    assert.equal(module.rawStatements.filter(statement => statement.parseError).length, 0,
        module.rawStatements.filter(statement => statement.parseError).map(statement => statement.content).join('\n'));
});

test('static linkage, access labels, inheritance and delegate macro signatures reach the type database', () => {
    const api = runtime();
    const module = api.load(`static int LocalOnly() { return 1; }
        class UBase : public UObject { public: virtual int Read() const { return 1; } };
        class UDerived : public UBase { int Hidden; public: using Super = UBase; int Read() const override { return 2; } };
        struct FPublic { int Value; };
        DECLARE_DYNAMIC_DELEGATE(FOnReady);
        DECLARE_DYNAMIC_DELEGATE_RetVal_OneParam(bool, FOnCheck, const FString&, Text);
        DECLARE_DYNAMIC_MULTICAST_DELEGATE_TwoParams(FChanged, int, Count, UObject, Object);`);
    assert.equal(module.globalSymbols.find(value => value.name === 'LocalOnly').isLocal, true);
    const derived = module.types.find(type => type.name === 'UDerived');
    assert.equal(derived.supertype, 'UBase');
    assert.equal(derived.findFirstSymbol('Hidden').isPrivate, true);
    assert.equal(derived.findFirstSymbol('Read').isPrivate, false);
    assert.equal(module.types.find(type => type.name === 'FPublic').findFirstSymbol('Value').isPrivate, false);
    assert.equal(module.types.find(type => type.name === 'FOnReady').isDelegate, true);
    const delegate = module.types.find(type => type.name === 'FOnCheck');
    assert.equal(delegate.delegateReturn, 'bool');
    assert.deepEqual(delegate.delegateArgs.map(arg => [arg.name, arg.typename]), [['Text', 'const FString&']]);
    assert.equal(module.types.find(type => type.name === 'FChanged').isEvent, true);
});

test('standard member, nonmember, call, index and rewritten comparison operators infer result types', () => {
    const api = runtime();
    const module = api.load(`struct FValue {
        int Value;
        int operator+(int Other) const { return Other; }
        double operator+(double Other) const { return Other; }
        int operator++() { return Value; }
        int operator++(int Dummy) { return Value; }
        int& operator[](int Index) { return Value; }
        int operator()(int Offset = 1) const { return Value; }
        int operator<=>(const FValue& Other) const { return 0; }
        bool operator==(const FValue& Other) const { return true; }
    };
    int operator+(int Left, const FValue& Right) { return Left; }
    void Probe() {
        FValue Value;
        auto Integral = Value + 2; auto Floating = Value + 2.0;
        auto Prefix = ++Value; auto Postfix = Value++;
        auto Indexed = Value[0]; auto Called = Value(); auto Reverse = 2 + Value;
        auto Equal = Value != Value; auto Less = Value < Value;
    }`);
    const values = variables(module);
    for (const name of ['Integral', 'Prefix', 'Postfix', 'Indexed', 'Called', 'Reverse']) assert.equal(values[name], 'int', name);
    assert.equal(values.Floating, 'double');
    assert.equal(values.Equal, 'bool');
    assert.equal(values.Less, 'bool');
    assert.ok(module.semanticOperators.size > 0);
});

test('a deleted best operator cannot fall back and ordinary script op names have no implicit role', () => {
    const api = runtime();
    const module = api.load(`struct FDeleted {
        int operator+(int Value) const = delete;
        double operator+(double Value) const { return Value; }
    };
    struct FOrdinary { int opAdd(int Value) const { return Value; } };
    void Probe() { FDeleted Deleted; FOrdinary Ordinary; }`);
    const scope = allScopes(module.rootscope).find(scope => scope.dbfunc?.name === 'Probe');
    const deleted = module.types.find(type => type.name === 'FDeleted');
    assert.equal(api.operators.methods(deleted, 'operator+').find(method => method.args[0].typename === 'int').isDeleted, true);
    assert.equal(api.operators.resolve(scope, deleted, api.db.GetTypeByName('int'), 'operator+'), null);
    assert.deepEqual(api.operators.methods(module.types.find(type => type.name === 'FOrdinary'), 'operator+'), []);
});

test('standard begin and dereference and native array/map range types drive auto variables', () => {
    const api = runtime();
    const module = api.load(`struct FCursor { int operator*() const { return 1; } };
        struct FRange { FCursor begin() { return FCursor(); } FCursor end() { return FCursor(); } };
        void Range() {
            FRange Values; for (auto Item : Values) { int Used = Item; }
            TArray<int> Integers; for (const auto& Number : Integers) { int Used = Number; }
            TMap<int,FString> Map; for (const auto& Pair : Map) { int Key = Pair.Key; }
        }`);
    const values = variables(module);
    assert.equal(values.Item, 'int');
    assert.equal(values.Number, 'const int&');
    assert.equal(values.Pair, 'const TPair<int,FString>&');
});


test('editor completions offer static and access labels without retired named argument snippets', () => {
    const api = runtime();
    let module = api.load('void Target(int First = 1, int Second = 2) {}\nvoid Use() { int FinalValue = 0; Target(Fi); }');
    let offset = module.content.indexOf('Target(Fi)') + 'Target(Fi'.length;
    const items = api.completions.Complete(module, module.getPosition(offset));
    assert.ok(items?.some(item => item.label === 'FinalValue'));
    assert.ok(items.every(item => !/^(First|Second)\s*=/.test(item.label)));
    module = api.load('sta', 'StaticCompletion');
    assert.ok(api.completions.Complete(module, module.getPosition(3)).some(item => item.label === 'static'));
    module = api.load('class AThing {\n    pub\n};', 'AccessCompletion');
    offset = module.content.indexOf('pub') + 3;
    assert.ok(api.completions.Complete(module, module.getPosition(offset)).some(item => item.label === 'public:'));
});
