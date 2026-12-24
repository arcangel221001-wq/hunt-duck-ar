/* Corre todas las pruebas de la página, una tras otra: node todas.js */
const { spawnSync } = require('child_process');
const fs = require('fs');
const { SALIDA } = require('./h');
const pasos = [
  ['correcciones.js', 'nueva'],
  ...(fs.existsSync(SALIDA + '/dorado-vieja.json') ? [] : [['dorado.js', 'vieja']]),
  ['dorado.js', 'nueva'],
  ['comparar.js'],
  ['azar.js', '110', '1', '40'],
  ['azar.js', '40', '5000', '60', '--d3'],
];
let mal = 0;
for (const p of pasos) {
  const r = spawnSync('node', p, { cwd: __dirname, encoding: 'utf8' });
  const sinExplicar = p[0] === 'comparar.js' && !/ 0 sin explicar/.test(r.stdout);
  if (r.status || sinExplicar) mal++;
  console.log(`\n$ node ${p.join(' ')}`);
  console.log(r.status || sinExplicar ? r.stdout + r.stderr : r.stdout.trim().split('\n').pop());
}
console.log(mal ? `\n${mal} con problemas` : '\nTodo en orden');
process.exitCode = mal ? 1 : 0;
