/* Corre todas las pruebas de la página: node todas.js. Van en dos filas a la vez */
const { spawn } = require('child_process');
const fs = require('fs');
const { SALIDA } = require('./h');
const filas = [
  [['correcciones.js', 'nueva'], ...(fs.existsSync(SALIDA + '/dorado-vieja.json') ? [] : [['dorado.js', 'vieja']]), ['dorado.js', 'nueva'], ['comparar.js']],
  [
    ['azar.js', '110', '1', '40'],
    ['azar.js', '40', '5000', '60', '--d3'],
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
