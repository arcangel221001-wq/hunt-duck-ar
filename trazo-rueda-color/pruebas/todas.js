/* Corre todas las pruebas de la página: node todas.js. Van en tres filas a la vez */
const { spawn } = require('child_process');
const fs = require('fs'),
  os = require('os');
const { SALIDA } = require('./h');
/* la referencia de la 2.7 se guarda, pero los píxeles cambian un poco de un procesador (o un Chromium) a otro: si cambió, se rehace */
const REF = SALIDA + '/dorado-vieja.json',
  HUELLA = SALIDA + '/equipo.txt',
  equipo = [os.cpus()[0].model, os.arch(), require('playwright').chromium.executablePath()].join(' · ');
if (fs.existsSync(REF) && (!fs.existsSync(HUELLA) || fs.readFileSync(HUELLA, 'utf8') !== equipo)) fs.unlinkSync(REF);
fs.writeFileSync(HUELLA, equipo);
const filas = [
  [['correcciones.js', 'nueva'], ...(fs.existsSync(REF) ? [] : [['dorado.js', 'vieja']]), ['dorado.js', 'nueva'], ['comparar.js']],
  [
    ['azar.js', '55', '1', '40'],
    ['azar.js', '20', '5000', '60', '--d3'],
  ],
  [
    ['azar.js', '55', '56', '40'],
    ['azar.js', '20', '5020', '60', '--d3'],
  ],
];
let mal = 0;
const correr = p =>
  new Promise(listo => {
    const h = spawn('node', p, { cwd: __dirname, stdio: ['ignore', 'pipe', 'pipe'] });
    let t = '';
    h.stdout.on('data', d => (t += d));
    h.stderr.on('data', d => (t += d));
    h.on('close', cod => {
      const falla = cod !== 0 || (p[0] === 'comparar.js' && !/ 0 sin explicar/.test(t));
      if (falla) mal++;
      console.log(`\n$ node ${p.join(' ')}\n${falla ? t : t.trim().split('\n').pop()}`);
      listo();
    });
  });
Promise.all(
  filas.map(async f => {
    for (const p of f) await correr(p);
  }),
).then(() => {
  console.log(mal ? `\n${mal} con problemas` : '\nTodo en orden');
  process.exitCode = mal ? 1 : 0;
});
