/* The id of a meter reads as MeterId{name='pipeline.run', tags=[tag(author=me),tag(pipeline=library)]} */
function parseMeterId(idStr) {
    const tags = {};
    for (const [, key, value] of idStr.matchAll(/tag\(([^=]+)=(.*?)\)(?=,tag\(|\])/gs)) {
        tags[key] = value;
    }
    return tags;
}

function getMetricTotal(metrics, key) {
    if (!metrics) return 0;
    const m = metrics[key];
    if (!m || !m.values) return 0;
    return Object.values(m.values).reduce((acc, v) => acc + (Number(v) || 0), 0);
}

function getSuccessRateClass(rate) {
    if (rate >= 0.99) return 'success-green';
    if (rate >= 0.90) return 'success-yellow';
    if (rate >= 0.80) return 'success-orange';
    return 'success-red';
}

function findNodeInData(data, id, type) {
    if (!data) return null;
    if (type === 'step' && data.steps) {
        const step = data.steps.find(s => s.id === id);
        if (step) return { name: step.id, type: 'step', data: step };
    }
    if (type === 'sink' && data.sinks) {
        const sink = data.sinks.find(s => s.id === id);
        if (sink) return { name: sink.id, type: 'sink', data: sink };
    }
    return null;
}

function computeBreakdowns(metric, tagKey) {
    if (!metric || !metric.values || Object.keys(metric.values).length === 0) return [];
    
    const groups = new Map();
    const ignoredTags = new Set(['pipeline', 'step', 'sink', 'component.family', tagKey]);

    Object.entries(metric.values).forEach(([idStr, rawValue]) => {
        const val = Number(rawValue) || 0;
        const allTags = parseMeterId(idStr);
        const label = allTags[tagKey] || 'unknown';

        const secondaryTags = [];
        Object.entries(allTags).forEach(([k, v]) => {
            /* Without a value, it is a tag that only other pipelines have */
            if (!ignoredTags.has(k) && v) {
                secondaryTags.push({ key: k, value: v });
            }
        });

        if (!groups.has(label)) {
            groups.set(label, { label: label, total: 0, lines: new Map() });
        }
        const grp = groups.get(label);
        grp.total += val;
        const line = JSON.stringify(secondaryTags);
        if (!grp.lines.has(line)) {
            grp.lines.set(line, { tags: secondaryTags, value: 0 });
        }
        grp.lines.get(line).value += val;
    });

    const sortedGroups = Array.from(groups.values()).sort((a, b) => b.total - a.total);
    const max = Math.max(...sortedGroups.map(g => g.total), 1);
    
    sortedGroups.forEach(g => {
        g.percentage = max > 0 ? (g.total / max) * 100 : 0;
        g.breakdowns = Array.from(g.lines.values()).sort((a, b) => b.value - a.value);
        g.hasSecondaryTags = g.breakdowns.some(b => b.tags.length > 0);
    });

    return sortedGroups;
}
