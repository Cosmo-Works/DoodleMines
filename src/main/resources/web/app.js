const byId = id => document.getElementById(id);
const number = value => value.toLocaleString('en-US');
const ores = ['Coal', 'Iron', 'Gold', 'Diamond', 'Emerald'];

function element(tag, text) {
    const node = document.createElement(tag);
    node.textContent = text;
    return node;
}

async function get(path) {
    const response = await fetch(path, {signal: AbortSignal.timeout(8000)});
    if (response.status === 404) return null;
    if (!response.ok) throw new Error('Service unavailable');
    return response.json();
}

let searchId = 0;

async function showPlayer(name) {
    const search = ++searchId;
    const message = byId('message');
    message.textContent = 'Looking up miner…';
    try {
        const player = await get('/api/player?name=' + encodeURIComponent(name));
        if (search !== searchId) return;
        if (!player) {
            message.textContent = 'No miner found. Check the exact username or join the server first.';
            return;
        }
        message.textContent = '';
        byId('player').textContent = player.name;
        byId('stats').textContent = number(player.mined) + ' blocks · ' + number(player.coins) +
            ' coins · Level ' + player.level + ' pickaxe';
        byId('inventory').replaceChildren(...ores.map(ore => {
            const row = document.createElement('div');
            row.append(element('dt', ore), element('dd', number(player.inventory[ore.toUpperCase()] ?? 0)));
            return row;
        }));
        byId('profile').showModal();
    } catch {
        if (search === searchId) message.textContent = 'Player lookup unavailable. Please try again.';
    }
}

byId('lookup').addEventListener('submit', event => {
    event.preventDefault();
    showPlayer(byId('name').value);
});

byId('join').addEventListener('click', () => {
    searchId++;
    byId('message').textContent = '';
    byId('guide').showModal();
});

function rankings(players) {
    const rows = byId('ranking');
    const focused = rows.contains(document.activeElement) ? document.activeElement.textContent : null;
    rows.replaceChildren(...players.slice(0, 5).map((player, index) => {
        const row = document.createElement('tr');
        const cell = document.createElement('td');
        const link = element('button', player.name);
        link.addEventListener('click', () => showPlayer(player.name));
        cell.append(link);
        row.append(element('td', String(index + 1).padStart(2, '0')), cell, element('td', number(player.mined)));
        return row;
    }));
    if (focused) {
        const miner = [...rows.querySelectorAll('button')].find(button => button.textContent === focused);
        (miner ?? byId('name')).focus({preventScroll: true});
    }
    byId('first').hidden = players.length > 0;
    byId('first').textContent = 'No miners yet. Join the mine to claim the first spot.';
}

function discoveries(items) {
    byId('discoveries').replaceChildren(...items.slice(0, 5).map(item => {
        const row = document.createElement('li');
        row.className = item.ore.toLowerCase();
        const text = document.createElement('div');
        const time = new Date(item.time);
        const date = element('time', time.toLocaleString(undefined, {
            month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit'
        }));
        date.dateTime = time.toISOString();
        text.append(element('strong', item.name), ' found ', element('b', row.className), date);
        row.append(text);
        return row;
    }));
    byId('quiet').hidden = items.length > 0;
    byId('quiet').textContent = 'Diamond and emerald finds will appear here as miners uncover them.';
}

function serverMetrics(server) {
    const format = (value, digits, unit = '') => Number.isFinite(value) ? value.toFixed(digits) + unit : '—';
    byId('cpu').textContent = format(server?.cpuPercent, 1, '%');
    byId('heap').textContent = format(server?.heapMiB, 0, ' MiB');
    byId('tps').textContent = format(server?.tps, 1);
    byId('mspt').textContent = format(server?.mspt, 2, ' ms');
}

async function refresh() {
    try {
        const data = await get('/api/summary');
        const left = 100 - data.mined % 100;
        byId('mined').textContent = number(data.mined);
        byId('progress').value = 100 - left;
        byId('next').textContent = number(data.mined + left);
        byId('remaining').textContent = left + ' to go';
        rankings(data.leaders);
        discoveries(data.discoveries);
        byId('operations').textContent = number(data.queries);
        byId('latency').textContent = data.averageMs.toFixed(1) + ' ms';
        byId('active').textContent = data.active;
        byId('idle').textContent = data.idle;
        serverMetrics(data.server);
        byId('refreshed').textContent = 'Updated ' + new Date().toLocaleTimeString();
        byId('outage').hidden = true;
        byId('status').textContent = 'Live';
        byId('status').className = 'online';
    } catch {
        serverMetrics();
        byId('status').textContent = 'Offline';
        byId('status').className = '';
        byId('outage').textContent = 'Live updates unavailable. Retrying in five seconds.';
        byId('outage').hidden = false;
        if (!byId('refreshed').textContent) {
            byId('first').textContent = 'Rankings unavailable.';
            byId('quiet').textContent = 'Discoveries unavailable.';
        }
    } finally {
        setTimeout(refresh, 5000);
    }
}

refresh();
