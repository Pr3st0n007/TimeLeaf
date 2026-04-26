package com.timeleaf.ui.tasks

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority

@Composable
fun TaskListScreen(navController: NavController) {
    val tasks = remember { mutableStateListOf<Task>() }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Tasks", style = MaterialTheme.typography.headlineMedium)
            TextButton(onClick = { navController.navigateUp() }) { Text("← Calendar") }
        }
        Spacer(modifier = Modifier.height(16.dp))
        if (tasks.isEmpty()) {
            Text("No tasks", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(tasks) { task ->
                    TaskCard(task)
                }
            }
        }
    }
}

@Composable
fun TaskCard(task: Task) {
    val priorityColor = when (task.priority) {
        TaskPriority.URGENT -> MaterialTheme.colorScheme.error
        TaskPriority.HIGH -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text(task.title, style = MaterialTheme.typography.titleSmall)
                task.dueDate?.let { Text("Due: $it", style = MaterialTheme.typography.bodySmall) }
            }
            Badge(containerColor = priorityColor) {
                Text(task.priority.name.lowercase())
            }
        }
    }
}
