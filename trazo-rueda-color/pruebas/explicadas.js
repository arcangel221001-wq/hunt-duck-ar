/* diferencias con la 2.7 que son errores corregidos (o cambios decididos) */
module.exports = {
  '^Filtro › Mosaico': 'W78: los cuadros de la última fila y la última columna quedaban transparentes, y cada cuadro es ahora el promedio de sus píxeles',
  '^Filtro › Desenfoque gaussiano… en máscara$': 'W78: las orillas del lienzo salían a medio desvanecer (cambia 1 de 255 en el borde)',
  Remolino: 'W24: el remolino mezclaba con el negro de los píxeles transparentes y dejaba orillas oscuras',
  '^Capa › Nueva capa en 1$': 'W46: dentro de un grupo de recorte, la capa nueva también se recorta (como en la versión tablet)',
  '^Capa › Capa vía (copiar|cortar) en 1$': 'W46: la capa nueva va encima del grupo de recorte, no en medio',
  '^Capa › Combinar hacia abajo en 3$': 'W16: combinar una capa recortada conserva cómo se ve',
  '^transformar escalar$': 'al escalar sin deformar cuenta lo que se avanza por la diagonal (antes mandaba el lado que más cambiaba, y algo delgado se disparaba)',
};
