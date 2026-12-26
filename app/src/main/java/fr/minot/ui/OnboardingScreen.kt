package fr.minot.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.minot.ui.theme.*

@Composable
fun Welcome(model:ModelUiState?,start:()->Unit,choose:()->Unit,skip:()->Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewport=maxHeight
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min=viewport)) {
            Row(Modifier.fillMaxWidth().padding(start=22.dp,end=12.dp,top=6.dp,bottom=4.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Pixel(Sprite.MINOT,Modifier.size(36.dp))
                Text("Minot",Modifier.padding(start=9.dp).weight(1f),fontWeight=FontWeight.Bold,
                    fontSize=23.sp,letterSpacing=(-.8).sp)
                TextButton(onClick=skip) { Text("Passer",color=colors.onSurfaceVariant) }
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth()) {
                Calanques(Modifier.fillMaxWidth())
                Mascot(Modifier.align(Alignment.BottomCenter).offset(y=(-14).dp).size(76.dp))
            }
            Column(Modifier.padding(horizontal=24.dp,vertical=22.dp)) {
                Caption("Bienvenue à bord",colors.primary)
                Spacer(Modifier.height(9.dp))
                Text("Ton IA de poche.",style=fonts.displaySmall)
                Spacer(Modifier.height(10.dp))
                Text("Écris ou dicte tes questions. Une fois ton modèle installé, Minot répond même hors connexion.",
                    style=fonts.bodyLarge,color=colors.onSurfaceVariant)
            }
            Spacer(Modifier.weight(1f))
            Column(Modifier.padding(start=22.dp,end=22.dp,bottom=18.dp)) {
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick=choose)
                    .padding(horizontal=6.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically) {
                    Pixel(Sprite.MOUNTAIN,Modifier.size(40.dp))
                    Column(Modifier.weight(1f).padding(horizontal=14.dp)) {
                        Text(model?.model?.name ?: "Modèle local",style=fonts.titleMedium)
                        Text("Changer de modèle",style=fonts.bodyMedium,color=colors.onSurfaceVariant)
                    }
                    Mark(Glyph.NEXT,colors.onSurfaceVariant,18.dp)
                }
                Spacer(Modifier.height(6.dp))
                if(model==null || model.downloaded) Primary("Commencer",click=start)
                else Primary("Télécharger · "+formatBytes(model.model.sizeBytes),Glyph.DOWNLOAD,click=start)
                Spacer(Modifier.height(13.dp))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                    Mark(Glyph.LOCK,colors.onSurfaceVariant,14.dp)
                    Text("Tes messages restent sur ton téléphone",Modifier.padding(start=6.dp),color=colors.onSurfaceVariant,style=fonts.bodySmall)
                }
            }
        }
    }
}
