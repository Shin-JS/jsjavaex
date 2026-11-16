'use strict';
// 설치본의 다른 커스텀 코드는 보존하고 CO 생성 factory만 갱신합니다.
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const id = 'DS/ENOChgGovernanceUX/scripts/view/ChgCreateChangeOrder';
const spec = require('../tests/runtime-hooks.json')[id];

function collect(source) {
    const modules = new Map();
    vm.runInNewContext(source, {define(name, deps, factory) {
        modules.set(name, {deps: Array.from(deps), factory});
    }}, {timeout: 5000});
    return modules;
}

function apply(source) {
    const modules = collect(source);
    const target = modules.get(id);
    if (!target) throw new Error('CO 생성 AMD 모듈을 찾지 못했습니다. 실제 ENOChgGovernanceUX.js 번들을 지정해 주세요.');
    const original = target.factory.toString();
    let changed = original;
    for (const edit of spec.changes) {
        const count = changed.split(edit.from).length - 1;
        if (count === 1) changed = changed.replace(edit.from, () => edit.to);
        else if (count !== 0 || !changed.includes(edit.to)) {
            throw new Error('CO 생성 코드가 R2026x 적용 기준과 다릅니다: ' + edit.from);
        }
    }
    if (!changed.includes('function sdxECCACOLaunch(')) {
        if (changed.includes('function sdxECCACOIsEnabled(')) throw new Error('불완전한 CO 연결 함수를 확인해 주세요.');
        const start = changed.indexOf('{') + 1;
        changed = changed.slice(0, start) + '\n' + spec.setup + '\n' + changed.slice(start);
    }
    const output = source.replace(original, () => changed);
    const after = collect(output);
    if (after.size !== modules.size) throw new Error('AMD 모듈 수가 달라졌습니다.');
    for (const [name, before] of modules) {
        const updated = after.get(name);
        if (!updated || JSON.stringify(before.deps) !== JSON.stringify(updated.deps) ||
                (name !== id && before.factory.toString() !== updated.factory.toString())) {
            throw new Error('CO 외 모듈 또는 AMD 의존성이 변경되었습니다: ' + name);
        }
    }
    return output;
}

if (require.main === module) {
    const [input, output] = process.argv.slice(2);
    if (!input || !output || path.resolve(input) === path.resolve(output)) {
        console.error('사용법: node tools/apply-co-entry.cjs <실제 ENOChgGovernanceUX.js> <별도 출력 경로>');
        process.exitCode = 1;
    } else {
        const result = apply(fs.readFileSync(input, 'utf8'));
        fs.writeFileSync(output, result, {encoding: 'utf8', flag: 'wx'});
        console.log('CO0/CO1/CO2/CO3 적용 완료: ' + output);
    }
}

module.exports = {apply};
